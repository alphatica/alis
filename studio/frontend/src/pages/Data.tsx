import { createEffect, createMemo, createSignal, For, on, onMount, Show } from 'solid-js';
import { api } from '../api';
import { InfoButton } from '../components/InfoButton';
import { Loaded } from '../components/Loaded';
import { Modal } from '../components/Modal';
import { StableLabel } from '../components/StableLabel';
import { Tabs } from '../components/Tabs';
import { createJob } from '../jobs';
import { onAppEvent } from '../live';
import { markets, trackJob } from '../state';
import { PagedTable, pagedSource, textColumns, type TextRow, VirtualTable } from '../table';
import { showError } from '../toasts';

type DirectoryListing = {
  path: string;
  parent: string | null;
  directories: { name: string; path: string }[];
};

type GpwStatus = {
  state: 'NONE' | 'INTERRUPTED' | 'READY';
  lastSession: number | null;
  missingDays: number;
  pagesLeft: number | null;
  instruments: number | null;
  estimatedSeconds: number;
  newConnectMissing: boolean;
};

type GpwProgress = { stage: string; done: number; total: number; secondsLeft: number; file: string | null };

type BrowserTarget = { title: string; load: (path: string) => void };

const STAGES: Record<string, string> = {
  INSTRUMENTS: 'Instrument lists',
  PAGES: 'Price histories',
  RAW: 'Raw files',
  NEWCONNECT: 'NewConnect sessions',
  TICKERS: 'Company cards',
  SESSIONS: 'Sessions',
  MONTHLY: 'Monthly statistics',
  DATA: 'Adjusted data',
  INDICATORS: 'Indicators',
};

const SEVERITY_CLASSES: Record<string, string> = { Error: 'event-error', Warning: 'event-warning' };

const EVENTS_URL = '/api/data/gpw/events';
const FILTER_DELAY_MILLIS = 300;

// Kept outside the component, so the state is still there after switching screens.
const [tab, setTab] = createSignal(0);
const [gpwView, setGpwView] = createSignal(0);
/** Directory shown in the browser; the server starts in the user's home directory. */
const [listing, setListing] = createSignal<DirectoryListing>();
const [browser, setBrowser] = createSignal<BrowserTarget>();
/** True while market data is being loaded: the markets table is hidden and the Load buttons are off until it is done. */
const [loading, setLoading] = createSignal(false);
/** URL of the running load, so its button can say "Loading…". */
const [loadingUrl, setLoadingUrl] = createSignal<string>();
const [gpwLoadingUrl, setGpwLoadingUrl] = createSignal<string>();
const [gpwStatus, setGpwStatus] = createSignal<GpwStatus>();
const [confirmation, setConfirmation] = createSignal<GpwStatus>();
const [progress, setProgress] = createSignal<GpwProgress>();
const [tickerInput, setTickerInput] = createSignal('');
const [ticker, setTicker] = createSignal('');

const update = createJob<unknown>('gpw', {
  reset: () => setProgress(undefined),
  event: (event, data) => {
    if (event === 'progress') {
      setProgress(data as GpwProgress);
    }
  },
});

const events = pagedSource(() => (ticker() ? `${EVENTS_URL}?ticker=${encodeURIComponent(ticker())}` : EVENTS_URL));
onAppEvent('data-loaded', () => events.load());

let filterTimer: number | undefined;

async function start(url: string, body?: unknown, onDone?: () => void) {
  try {
    const { jobId } = await api.post<{ jobId: string }>(url, body);
    trackJob(jobId, onDone);
  } catch (e) {
    showError(e);
    onDone?.();
  }
}

/** Loading replaces the markets: the old table is cleared at once and the new one shown when loading ends. */
function load(url: string, body?: unknown) {
  markets.clear();
  setLoading(true);
  setLoadingUrl(url);
  start(url, body, () => {
    setLoading(false);
    setLoadingUrl(undefined);
    markets.load();
  });
}

function gpwLoad(url: string, body?: unknown) {
  setGpwLoadingUrl(url);
  start(url, body, () => {
    setGpwLoadingUrl(undefined);
    refreshStatus();
  });
}

const gpwBusy = () => update.running() || gpwLoadingUrl() !== undefined;

function refreshStatus() {
  api.get<GpwStatus>('/api/data/gpw/status').then(setGpwStatus, showError);
}

async function updateAndLoad() {
  let status: GpwStatus;
  try {
    status = await api.get<GpwStatus>('/api/data/gpw/status');
  } catch (e) {
    showError(e);
    return;
  }
  setGpwStatus(status);
  if (status.state === 'READY' && !status.newConnectMissing) {
    runUpdate(false);
  } else {
    setConfirmation(status);
  }
}

function runUpdate(full: boolean) {
  setConfirmation(undefined);
  update.start(() => api.post<{ jobId: string }>('/api/data/update-load', { full }));
}

function filterEvents(value: string) {
  setTickerInput(value);
  window.clearTimeout(filterTimer);
  filterTimer = window.setTimeout(() => {
    setTicker(value.trim());
    events.load();
  }, FILTER_DELAY_MILLIS);
}

function isoDate(time: number): string {
  const text = String(time);
  return `${text.slice(0, 4)}-${text.slice(4, 6)}-${text.slice(6, 8)}`;
}

function duration(seconds: number): string {
  if (seconds < 60) {
    return `${Math.max(1, Math.round(seconds))} s`;
  }
  const minutes = Math.round(seconds / 60);
  if (minutes < 60) {
    return `${minutes} min`;
  }
  const rest = minutes % 60;
  return rest === 0 ? `${Math.floor(minutes / 60)} h` : `${Math.floor(minutes / 60)} h ${rest} min`;
}

function statusText(status: GpwStatus): string {
  switch (status.state) {
    case 'READY': {
      if (status.newConnectMissing) {
        return `NewConnect history missing · ~${duration(status.estimatedSeconds)}`;
      }
      const missing = status.missingDays;
      const sessions = missing === 1 ? '1 session missing' : `${missing} sessions missing`;
      return `Data to ${isoDate(status.lastSession!)} · ${missing === 0 ? 'up to date' : sessions}`;
    }
    case 'INTERRUPTED':
      return status.pagesLeft === null
        ? `Download interrupted · ~${duration(status.estimatedSeconds)}`
        : `Download interrupted · ${status.pagesLeft} pages left · ~${duration(status.estimatedSeconds)}`;
    case 'NONE':
      return 'No GPW data';
  }
}

function progressText(p: GpwProgress): string {
  const text = `${STAGES[p.stage] ?? p.stage} · ${p.done}/${p.total}`;
  return p.secondsLeft >= 0 ? `${text} · ~${duration(p.secondsLeft)}` : text;
}

async function browse(path?: string) {
  try {
    const query = path === undefined ? '' : `?path=${encodeURIComponent(path)}`;
    setListing(await api.get<DirectoryListing>(`/api/data/directories${query}`));
  } catch (e) {
    showError(e);
  }
}

function openBrowser(target: BrowserTarget) {
  setBrowser(target);
  browse(listing()?.path);
}

function loadDirectory(path: string) {
  const target = browser();
  setBrowser(undefined);
  target?.load(path);
}

function loadStooqDirectory(path: string) {
  // Never two loads at once
  if (!loading()) {
    load('/api/data/load-pl-directory', { directory: path });
  }
}

function loadGpwDirectory(path: string) {
  if (!gpwBusy()) {
    gpwLoad('/api/data/load-directory', { directory: path });
  }
}

function DirectoryBrowser() {
  return (
    <Modal open={browser() !== undefined} onClose={() => setBrowser(undefined)} title={browser()?.title ?? ''}>
      <div class="dir-browser">
        <div class="dir-current">
          <button
            class="btn"
            type="button"
            disabled={!listing()?.parent}
            onClick={() => browse(listing()!.parent!)}
          >
            ↑ Up
          </button>
          <code class="dir-path">{listing()?.path}</code>
        </div>
        <ul class="dir-list">
          <For each={listing()?.directories} fallback={<li class="dir-empty muted">No subdirectories</li>}>
            {(entry) => (
              <li class="dir-row">
                <button class="dir-name" type="button" onClick={() => browse(entry.path)}>
                  📁 {entry.name}
                </button>
                <button class="btn btn-primary" type="button" onClick={() => loadDirectory(entry.path)}>
                  Load
                </button>
              </li>
            )}
          </For>
        </ul>
        <div class="toolbar dialog-actions">
          <button class="btn" type="button" onClick={() => setBrowser(undefined)}>
            Cancel
          </button>
        </div>
      </div>
    </Modal>
  );
}

function DownloadDialog() {
  const newConnectOnly = () => confirmation()?.state === 'READY';
  const intro = (status: GpwStatus) => {
    const time = `Estimated time: ~${duration(status.estimatedSeconds)}.`;
    if (status.state === 'READY') {
      return (
        'Alis will download the daily NewConnect statistics since 2007-08-30 from newconnect.pl, so that companies quoted ' +
        `on the main market also have their NewConnect history. ${time}`
      );
    }
    return status.state === 'INTERRUPTED' && status.pagesLeft !== null
      ? `${status.pagesLeft} of ${status.instruments} instruments left. ${time}`
      : `Alis will download the full price history of ${status.instruments} instruments (stocks and indices) from gpw.pl ` +
          `and the daily NewConnect statistics since 2007-08-30 from newconnect.pl. ${time}`;
  };
  return (
    <Modal
      open={confirmation() !== undefined}
      onClose={() => setConfirmation(undefined)}
      title={newConnectOnly() ? 'Download NewConnect history' : 'Download all GPW data'}
    >
      <div class="download-dialog">
        <p>{intro(confirmation()!)}</p>
        <p>
          You can cancel at any time and resume later; downloaded pages are kept. Alis Studio must keep running and the
          computer must stay awake until the download ends.
        </p>
        <p class="muted">
          Data source: gpw.pl and newconnect.pl. Delayed data is free for your own use. Passing it on, also as files
          computed from it, requires a licence from GPW.
        </p>
        <div class="actions dialog-actions">
          <button class="btn" type="button" onClick={() => setConfirmation(undefined)}>
            Cancel
          </button>
          <button class="btn btn-primary" type="button" onClick={() => runUpdate(true)}>
            Download
          </button>
        </div>
      </div>
    </Modal>
  );
}

function UpdateProgress() {
  const percent = () => {
    const p = progress();
    return p && p.total > 0 ? (100 * p.done) / p.total : 0;
  };
  return (
    <div class="gpw-progress">
      <div class="backtest-progress">
        <div class="progress" role="progressbar" aria-valuemin={0} aria-valuemax={100} aria-valuenow={Math.round(percent())}>
          <span style={{ width: `${percent()}%` }} />
        </div>
        <span class="muted">{progress() ? progressText(progress()!) : 'Starting…'}</span>
        <span class="muted gpw-file" title={progress()?.file ?? ''}>
          {progress()?.file ?? '\u00a0'}
        </span>
      </div>
      <button class="btn" type="button" disabled={update.stopping()} onClick={() => update.stop()}>
        <StableLabel labels={['Cancel', 'Cancelling…']} current={update.stopping() ? 1 : 0} />
      </button>
    </div>
  );
}

function EventsTable() {
  onMount(() => events.load());
  const base = textColumns(() => events.data()?.columns);
  const index = (title: string) => base().findIndex((column) => column.title === title);
  const columns = createMemo(() => {
    const kind = index('Kind');
    return base().map((column, i) =>
      column.title === 'Help'
        ? {
            ...column,
            cell: (row: TextRow) => (row.text[i] ? <InfoButton text={row.text[i]} label={row.text[kind]} /> : ''),
          }
        : column,
    );
  });
  const rowClass = (row: TextRow) => SEVERITY_CLASSES[row.text[index('Severity')]];
  return (
    <Loaded store={events}>
      {() => (
        <VirtualTable
          columns={columns()}
          source={events}
          emptyMessage={events.data()?.emptyMessage}
          widest={events.widest()}
          rowClass={rowClass}
        />
      )}
    </Loaded>
  );
}

function TickerFilter() {
  return (
    <input
      type="text"
      class="ticker-filter"
      placeholder="Ticker"
      aria-label="Ticker"
      value={tickerInput()}
      onInput={(event) => filterEvents(event.currentTarget.value)}
    />
  );
}

function GpwTab() {
  onMount(refreshStatus);
  createEffect(on(update.running, (running) => !running && refreshStatus(), { defer: true }));
  return (
    <div class="fill-column">
      <div class="toolbar">
        <button class="btn btn-primary" type="button" disabled={gpwBusy()} onClick={updateAndLoad}>
          <StableLabel labels={['Update & Load', 'Updating…']} current={update.running() ? 1 : 0} />
        </button>
        <button class="btn" type="button" disabled={gpwBusy()} onClick={() => gpwLoad('/api/data/load')}>
          <StableLabel labels={['Load', 'Loading…']} current={gpwLoadingUrl() === '/api/data/load' ? 1 : 0} />
        </button>
        <button
          class="btn"
          type="button"
          disabled={gpwBusy()}
          onClick={() => openBrowser({ title: 'Load GPW from directory', load: loadGpwDirectory })}
        >
          <StableLabel
            labels={['Load from directory…', 'Loading…']}
            current={gpwLoadingUrl() === '/api/data/load-directory' ? 1 : 0}
          />
        </button>
        <Show when={!update.running() && gpwStatus()}>
          {(status) => <span class="muted">{statusText(status())}</span>}
        </Show>
      </div>
      <Show when={update.running()}>
        <UpdateProgress />
      </Show>
      <DownloadDialog />
      <Tabs
        selected={gpwView()}
        onSelect={setGpwView}
        tabs={[
          { label: 'Events', content: () => <EventsTable />, actions: () => <TickerFilter /> },
          { label: 'Markets', content: () => <Loaded store={markets}>{() => <PagedTable source={markets} />}</Loaded> },
        ]}
      />
    </div>
  );
}

function StooqTab() {
  return (
    <div class="fill-column">
      <div class="toolbar">
        <a class="btn" href="https://stooq.pl/db/h/" target="_blank" rel="noopener">
          Open Stooq.pl ↗
        </a>
        <button class="btn" type="button" onClick={() => start('/api/data/unzip')}>
          Unzip downloaded
        </button>
        <button class="btn btn-primary" type="button" disabled={loading()} onClick={() => load('/api/data/load-pl')}>
          <StableLabel labels={['Load PL', 'Loading…']} current={loadingUrl() === '/api/data/load-pl' ? 1 : 0} />
        </button>
        <button class="btn btn-primary" type="button" disabled={loading()} onClick={() => load('/api/data/load-us')}>
          <StableLabel labels={['Load US', 'Loading…']} current={loadingUrl() === '/api/data/load-us' ? 1 : 0} />
        </button>
        <button
          class="btn"
          type="button"
          disabled={loading()}
          onClick={() => openBrowser({ title: 'Load PL from directory', load: loadStooqDirectory })}
        >
          <StableLabel
            labels={['Load PL from directory…', 'Loading…']}
            current={loadingUrl() === '/api/data/load-pl-directory' ? 1 : 0}
          />
        </button>
      </div>
      <Show when={!loading()}>
        <Loaded store={markets}>{() => <PagedTable source={markets} />}</Loaded>
      </Show>
    </div>
  );
}

export function Data() {
  return (
    <div class="page-fill">
      <div class="fill-column">
        <Tabs
          selected={tab()}
          onSelect={setTab}
          tabs={[
            { label: 'GPW', content: () => <GpwTab /> },
            { label: 'Stooq', content: () => <StooqTab /> },
          ]}
        />
      </div>
      <DirectoryBrowser />
    </div>
  );
}
