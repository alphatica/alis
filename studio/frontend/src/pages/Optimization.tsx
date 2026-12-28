// Strategies → Optimization: settings, iteration count and Start/Stop on the left,
// the best 100 results on the right. Results arrive live from the optimization job; "View" shows a result's
// parameters as Java code. The job and its results live on the backend: after reopening the GUI the last optimization
// is shown again, with its settings in the form.

import { createEffect, createMemo, createRoot, createSignal, on } from 'solid-js';
import { api, download, type ErrorMessage } from '../api';
import { JobFailed } from '../components/ErrorBox';
import { Field } from '../components/Field';
import { Loaded } from '../components/Loaded';
import { ParamsDialog } from '../components/ParamsDialog';
import { Select } from '../components/Select';
import { StableLabel } from '../components/StableLabel';
import { type ColumnSpec, numberFormat, type Value } from '../format';
import { createJob } from '../jobs';
import { showError } from '../toasts';
import { followDefaults, optimizationOptions } from '../state';
import { type Column, rowHighlights, staticSource, valueColumns, VirtualTable } from '../table';

/** One row of the results; `cells` are the values of the results columns. */
type Result = { score: number; cells: Value[]; params: string[] };

/** The form as sent to the backend (OptimizationApi.StartRequest). */
type OptimizationInput = {
  strategy: string;
  startTime: string;
  endTime: string;
  commissionRate: string;
  initialCapital: string;
  resultVerifier: string;
  parametersSelection: string;
  scorer: string;
  maxPermutations: string;
};

// Kept outside the component, so the form, the running job and the results survive switching screens.
const [strategy, setStrategy] = createSignal('');
const [startTime, setStartTime] = createSignal('');
const [endTime, setEndTime] = createSignal('');
const [commissionRate, setCommissionRate] = createSignal('');
const [initialCapital, setInitialCapital] = createSignal('');
const [resultVerifier, setResultVerifier] = createSignal('');
const [parametersSelection, setParametersSelection] = createSignal('');
const [scorer, setScorer] = createSignal('');
const [maxPermutations, setMaxPermutations] = createSignal('');

const [iterations, setIterations] = createSignal<number>();
const [results, setResults] = createSignal<Result[]>([]);
const highlights = rowHighlights<Result>((row) => row.params.join('\n'));
const [lastError, setLastError] = createSignal<ErrorMessage>();
const [shown, setShown] = createSignal<Result>();
/** Strategy of the shown results, for the CSV file name. */
const [resultStrategy, setResultStrategy] = createSignal('');

const job = createJob<OptimizationInput>('optimization', {
  reset: () => {
    setResults([]);
    highlights.clear();
    setIterations(undefined);
    setLastError(undefined);
  },
  // Max permutations last: changing the strategy or the parameters selection resets it (effect below)
  restore: (input) => {
    setResultStrategy(input.strategy);
    setStrategy(input.strategy);
    setStartTime(input.startTime);
    setEndTime(input.endTime);
    setCommissionRate(input.commissionRate);
    setInitialCapital(input.initialCapital);
    setResultVerifier(input.resultVerifier);
    setParametersSelection(input.parametersSelection);
    setScorer(input.scorer);
    setMaxPermutations(input.maxPermutations);
  },
  event: (event, data) => {
    if (event === 'results') {
      setResults(data as Result[]);
    } else if (event === 'iterations') {
      setIterations(data as number);
    }
  },
  failed: setLastError,
});
const { running, stopping, started } = job;

/** Keeps the current choice while the backend still offers it, otherwise takes the first option. */
function keepOrFirst(current: () => string, set: (value: string) => void, options: string[]) {
  if (!options.includes(current())) {
    set(options[0] ?? '');
  }
}

// Defaults from the backend, like in Backtest, except while the form shows the settings of a job found after
// reopening the GUI or of the running one; max permutations is reset whenever the strategy or the parameters
// selection changes.
createRoot(() => {
  createEffect(() => {
    const options = optimizationOptions.data();
    if (options) {
      keepOrFirst(strategy, setStrategy, options.strategies);
      keepOrFirst(resultVerifier, setResultVerifier, options.resultVerifiers);
      keepOrFirst(parametersSelection, setParametersSelection, options.parametersSelections);
      keepOrFirst(scorer, setScorer, options.scorers);
    }
  });
  followDefaults(
    () => optimizationOptions.data()?.defaults,
    (defaults) => {
      if (running() || job.restored()) {
        return;
      }
      setStartTime(defaults.startTime);
      setEndTime(defaults.endTime);
      setCommissionRate(defaults.commissionRate);
      setInitialCapital(defaults.initialCapital);
    },
  );
  createEffect(
    on([strategy, parametersSelection], ([name, selection]) => {
      const count = optimizationOptions.data()?.maxPermutations[name]?.[selection];
      if (count !== undefined) {
        setMaxPermutations(String(count));
      }
    }),
  );
});

const isFullPermutation = () => parametersSelection() === optimizationOptions.data()?.fullPermutation;

function start() {
  const input: OptimizationInput = {
    strategy: strategy(),
    startTime: startTime(),
    endTime: endTime(),
    commissionRate: commissionRate(),
    initialCapital: initialCapital(),
    resultVerifier: resultVerifier(),
    parametersSelection: parametersSelection(),
    scorer: scorer(),
    maxPermutations: maxPermutations(),
  };
  setResultStrategy(input.strategy);
  job.start(() => api.post<{ jobId: string }>('/api/optimization', input));
}

async function exportResults() {
  try {
    await download('/api/optimization/results.csv', `${resultStrategy() || 'optimization'}-results.csv`);
  } catch (e) {
    showError(e);
  }
}

export function Optimization() {
  return (
    <div class="page-fill">
      <ParamsDialog
        params={shown()?.params}
        title={`Score ${numberFormat(0, 2).format(shown()?.score ?? 0)}`}
        onClose={() => setShown(undefined)}
      />
      <div class="split split-narrow split-stretch">
        <div class="sidebar">
          <Loaded store={optimizationOptions}>{(options) => <SettingsForm options={options()} />}</Loaded>
        </div>
        <div class="fill-column">
          <h2>Optimization results</h2>
          <Loaded store={optimizationOptions}>{(options) => <ResultsTable columns={options().results} />}</Loaded>
        </div>
      </div>
    </div>
  );
}

function SettingsForm(props: { options: { strategies: string[]; resultVerifiers: string[]; parametersSelections: string[]; scorers: string[] } }) {
  return (
    <form
      class="form-stack"
      onSubmit={(event) => {
        event.preventDefault();
        if (!running()) {
          start();
        }
      }}
    >
      <Select id="optimization-strategy" label="Strategy" value={strategy()} onChange={setStrategy} options={props.options.strategies} disabled={running()} />
      <Field id="optimization-start" label="Start time" placeholder="yyyymmdd" inputmode="numeric" disabled={running()} value={startTime()} onInput={setStartTime} />
      <Field id="optimization-end" label="End time" placeholder="yyyymmdd" inputmode="numeric" disabled={running()} value={endTime()} onInput={setEndTime} />
      <Field
        id="optimization-commission"
        label="Commission rate"
        inputmode="decimal"
        title="Fraction of the order value, e.g. 0.01"
        disabled={running()}
        value={commissionRate()}
        onInput={setCommissionRate}
      />
      <Field id="optimization-capital" label="Initial capital" inputmode="decimal" disabled={running()} value={initialCapital()} onInput={setInitialCapital} />
      <Select id="optimization-verifier" label="Result verifier" value={resultVerifier()} onChange={setResultVerifier} options={props.options.resultVerifiers} disabled={running()} />
      <Select
        id="optimization-selection"
        label="Parameters selection"
        value={parametersSelection()}
        onChange={setParametersSelection}
        options={props.options.parametersSelections}
        disabled={running()}
      />
      <Select id="optimization-scorer" label="Result scorer" value={scorer()} onChange={setScorer} options={props.options.scorers} disabled={running()} />
      <Field
        id="optimization-max-permutations"
        label="Max permutations"
        inputmode="numeric"
        title={isFullPermutation() ? 'Full permutation tries every combination of parameters' : undefined}
        disabled={running() || isFullPermutation()}
        value={maxPermutations()}
        onInput={setMaxPermutations}
      />
      <span class="muted">
        Iterations: {iterations() === undefined ? (running() ? '…' : '—') : numberFormat(0).format(iterations()!)}
      </span>
      <JobFailed error={lastError()} />
      <div class="sidebar-buttons">
        <button class="btn btn-primary" type="submit" disabled={running() || !strategy()}>
          <StableLabel labels={['Start', 'Running…']} current={running() ? 1 : 0} />
        </button>
        <button class="btn" type="button" disabled={!running() || stopping()} onClick={job.stop}>
          <StableLabel labels={['Stop', 'Stopping…']} current={stopping() && running() ? 1 : 0} />
        </button>
      </div>
      <div class="sidebar-buttons sidebar-buttons-stack">
        <button class="btn" type="button" disabled={results().length === 0} onClick={exportResults}>
          Export to CSV
        </button>
      </div>
    </form>
  );
}

function ResultsTable(props: { columns: ColumnSpec[] }) {
  const columns = createMemo<Column<Result>[]>(() => [
    ...valueColumns(props.columns, (row: Result) => row.cells),
    {
      title: 'Params',
      cell: (row: Result) => (
        <button class="link-button" type="button" onClick={() => setShown(row)}>
          View
        </button>
      ),
    },
  ]);
  return (
    <VirtualTable
      columns={columns()}
      source={staticSource(results, highlights)}
      emptyMessage={running() ? 'No results yet.' : started() ? 'No results.' : 'Start an optimization to see its results.'}
    />
  );
}
