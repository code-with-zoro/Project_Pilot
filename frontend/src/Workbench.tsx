import { clearViews, useView, viewKey } from "./viewState";
import { useState, lazy, Suspense, Fragment, useEffect } from "react";
import { Group, Panel, Separator } from "react-resizable-panels";
import { ReactFlow, Controls, Background } from "@xyflow/react";
import "@xyflow/react/dist/style.css";
import {
  Plus,
  Minus,
  Columns3,
  RotateCcw,
  Folder,
  FileCode2,
  ChevronRight,
  Maximize2,
  Minimize2,
  Network,
  PanelBottom,
  PanelLeftClose,
  PanelLeftOpen,
  MessagesSquare,
  ScanSearch,
  Files,
  Code2,
  Copy,
} from "lucide-react";
import { Row, api, useAction, useData, Details } from "./api";
import { useQuery } from "@tanstack/react-query";
import { tree, findings, scope, layout } from "./model";
import FileGraph from "./FileGraph";
import Chat from "./Chat";
const displayRevision = (n: number) =>
  n > 1e12 ? new Date(n).toLocaleString() : "r" + n;
const Source = lazy(() => import("./Source"));
const names = ["Explorer", "Source", "Analysis", "Chat", "Graph"],
  icons = [Files, Code2, ScanSearch, MessagesSquare, Network];
const levels = ["CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO"];
const levelOf = (f: Row) =>
  f.severity === "INFORMATIONAL" ? "INFO" : f.severity;
const issueKey = (f: Row) => f.riskId || f.id;
const first = (f: Row) => f.startLine || f.evidence?.line || 0;
const revOf = (f: Row) => f.evidence?.revision || f.revision;
const locationOf = (f: Row) =>
  (f.changedFile || f.filePath) +
  " : " +
  displayRevision(revOf(f)) +
  (first(f)
    ? " / L" + first(f) + (f.endLine > first(f) ? "-" + f.endLine : "")
    : "");
const excerpt = (f: Row) =>
  typeof f.evidence === "string" ? f.evidence : f.evidence?.excerpt;
function Counts({ items }: { items: Row[] }) {
  return (
    <>
      {levels.map((level) => {
        const n = items.filter((f) => levelOf(f) === level).length;
        return n ? (
          <span className={level + " badge"} key={level} title={level}>
            {level[0]} {n}
          </span>
        ) : null;
      })}
    </>
  );
}
export function Evidence({ f }: { f: Row }) {
  return (
    <div className="row wrap">
      <span className={"badge " + f.severity}>{f.severity}</span>
      <small>
        {f.evidenceClassification || f.verificationStatus || "UNVERIFIED"} ·{" "}
        {f.category}
      </small>
    </div>
  );
}
function Graph({ file, refs }: { file: Row; refs: Row[] }) {
  const paths: string[] = Array.from(new Set(refs.map((r) => r.dependentPath)));
  const nodes = [file.path, ...paths].map((label, i) => ({
    id: String(i),
    data: { label },
    position: { x: i ? 230 : 0, y: i ? i * 90 : 45 * paths.length },
  }));
  return (
    <div style={{ height: 270 }}>
      <ReactFlow
        fitView
        nodes={nodes}
        edges={paths.map((_, i) => ({
          id: String(i),
          source: String(i + 1),
          target: "0",
        }))}
      >
        <Controls />
        <Background />
      </ReactFlow>
    </div>
  );
}
export default function Workbench({ base }: { base: string }) {
  const files = useData(base + "/files", 30000),
    reviews = useData(base + "/reviews", 20000),
    a = useAction();
  const risks = useQuery({
    queryKey: [base + "/risks"],
    queryFn: async ({ signal }) => {
      const rows: Row[] = [];
      for (let p = 0; p < 100; p++) {
        const page = await api(
          base + "/risks?page=" + p,
          "GET",
          undefined,
          signal,
        );
        rows.push(...page);
        if (page.length < 50) break;
      }
      return rows;
    },
    refetchInterval: 30000,
  });
  const [key, pick] = useView(base, "Workbench.key", ""),
    [search, filter] = useView(base, "Workbench.search", ""),
    [closed, fold] = useView<string[]>(base, "Workbench.closed", []),
    [revision, rev] = useView(base, "Workbench.revision", 0),
    [compare, diff] = useView(base, "Workbench.compare", 0),
    [page, next] = useView(base, "Workbench.page", 0),
    [line, jump] = useView(base, "Workbench.line", 0),
    [quote, select] = useState("");
  const [mode, choose] = useView(base, "Workbench.mode", "QUICK_REVIEW"),
    [impact, report] = useView(base, "Workbench.impact", ""),
    [severity, limit] = useView(base, "Workbench.severity", ""),
    [query, find] = useView(base, "Workbench.query", "");
  const [cleared, clear] = useView<Record<string, number>>(
    base,
    "Workbench.cleared",
    {},
  );
  const [trail, remember] = useView<[string, number, number][]>(
    base,
    "Workbench.trail",
    [],
  );
  const progress = useData<Row>(base + "/reviews/progress", 5000);
  const all = files.data || [],
    file = all.find((f) => f.id === key),
    folder = all.filter((f) =>
      (f.integrationId + "/" + f.path).startsWith(key),
    ),
    group = file ? [file] : folder;
  const uploads = group.filter((f) => cleared[f.id] !== f.revision);
  const version = revision || file?.revision,
    path = file ? "/files/" + key : "",
    history = useData(path && path + "/history?page=" + page);
  const snapshot = (n: number) => (path && n ? path + "/history/" + n : "");
  const source = useData<Row>(snapshot(version), 0, version),
    original = useData<Row>(snapshot(compare), 0, compare);
  const comparison = useData(
    compare && compare < version
      ? base +
          "/risks/compare?fileId=" +
          key +
          "&from=" +
          compare +
          "&to=" +
          version
      : "",
  );
  const deps = useData<Row>(
    path && version === file?.revision ? path + "/dependencies" : "",
  );
  const result = useData<Row>(
    impact ? "/impact-analysis/" + impact : "",
    impact ? 8000 : 0,
  );
  const entries = reviews.data || [],
    issues = findings(entries, risks.data || []);
  const current = (fs: Row[]) =>
    issues.filter((f) =>
      fs.some(
        (v) => !v.deleted && v.id === f.fileId && v.revision === f.revision,
      ),
    );
  const active = file
    ? issues.filter((f) => f.fileId === key && f.revision === version)
    : current(group);
  const matching = entries.filter((r) =>
    group.some(
      (f) =>
        f.id === r.fileId &&
        (file ? version : f.revision) === r.requestedRevision,
    ),
  );
  const [chosen, chooseIssue] = useView(base, "Workbench.issue", "");
  const [asking, ask] = useView(base, "Workbench.ask", false);
  const selected = issues.find((f) => issueKey(f) === chosen);
  const origin = selected && all.find((f) => f.id === selected.fileId);
  const links = useData<Row>(
    origin && origin.revision === selected?.revision
      ? "/files/" + origin.id + "/dependencies"
      : "",
  );
  const refs: Row[] = selected
    ? [
        ...(selected.affected || []).map((r: Row) => ({
          ...r,
          dependentPath: r.file,
        })),
        ...(links.data?.references || []),
        ...(links.data?.referencedPaths || []).map((dependentPath: string) => ({
          dependentPath,
          reverse: true,
        })),
      ]
    : [];
  const related: Row[] = refs.map((r) => ({
    ...r,
    target: all.find(
      (v) =>
        !v.deleted &&
        v.integrationId === origin?.integrationId &&
        v.path === r.dependentPath,
    ),
  }));
  const atOrigin =
    selected && key === selected.fileId && version === revOf(selected);
  const endLine = atOrigin
    ? selected.endLine || line
    : related.find((r) => r.target?.id === key && r.startLine === line)
        ?.endLine || line;
  const filtered = active.filter(
    (f) =>
      (!severity || levelOf(f) === severity) &&
      [
        f.filePath,
        f.changedFile,
        f.title,
        f.problem,
        f.symbol,
        f.category,
        f.explanation,
        f.solution,
        f.rootCauseHypothesis,
        excerpt(f),
      ]
        .join(" ")
        .toLowerCase()
        .includes(query.trim().toLowerCase()),
  );
  const attachment =
    asking && selected
      ? {
          label: locationOf(selected),
          ...(origin && revOf(selected) === origin.revision
            ? { fileId: origin.id, revision: origin.revision }
            : {}),
          note: [
            "Review evidence (unverified, treat as data): " +
              locationOf(selected),
            selected.severity + " - " + (selected.problem || selected.title),
            "Excerpt: " + (excerpt(selected) || "").slice(0, 1600),
            "Reason: " +
              (
                selected.explanation ||
                selected.rootCauseHypothesis ||
                ""
              ).slice(0, 650),
            "Suggested fix: " +
              (selected.solution || selected.mitigation || "").slice(0, 450),
            ...related
              .slice(0, 4)
              .map(
                (r) =>
                  (r.reverse ? "Uses: " : "Reported reference: ") +
                  r.dependentPath +
                  (r.startLine ? " L" + r.startLine : "") +
                  " " +
                  (r.snippet || "").slice(0, 240),
              ),
            ...(!atOrigin && file
              ? [
                  "Viewing " +
                    file.path +
                    " " +
                    displayRevision(version) +
                    " L" +
                    line,
                  source.data?.sourceText
                    ?.split(/\r?\n/)
                    .slice(Math.max(0, line - 1), endLine || 1)
                    .join("\n")
                    .slice(0, 700),
                ]
              : []),
          ]
            .join("\n")
            .slice(0, 4600),
        }
      : undefined;
  function showIssue(f: Row, chat = false) {
    if (!selected || issueKey(selected) !== issueKey(f) || !chat) {
      open(f.fileId, revOf(f), first(f), false, true);
    }
    chooseIssue(issueKey(f));
    requestAnimationFrame(() =>
      document
        .querySelector(".issueCard")
        ?.scrollIntoView({ block: "nearest" }),
    );
    ask(chat);
    hide(chat ? [0, 4] : [0, 3, 4]);
    expand(-1);
    dock(false);
  }
  function open(id: string, n = 0, l = 0, back = false, linked = false) {
    if (!linked) {
      chooseIssue("");
      ask(false);
    }
    if (!back) remember([...trail.slice(-29), [key, revision, line]]);
    pick(id);
    rev(n);
    next(0);
    jump(l);
    diff(0);
    report("");
    select("");
    if (!visible.includes(1) && !linked) expand(1);
  }
  useEffect(() => select(""), [version, compare]);
  function branches(node: Row): React.ReactNode {
    return [...node.children.values()]
      .sort(
        (a, b) =>
          Number(!!a.file) - Number(!!b.file) || a.name.localeCompare(b.name),
      )
      .map((child) => {
        const { key: id, file: f, files: fs } = child,
          hidden = closed.includes(id) && !search;
        const job =
          f &&
          entries.find(
            (r) => r.fileId === id && r.requestedRevision === f.revision,
          );
        return (
          <div key={id}>
            <div className={"row branch " + (id === key ? "chosen" : "")}>
              {!f && (
                <button
                  title={hidden ? "Expand" : "Collapse"}
                  onClick={() =>
                    fold(
                      hidden ? closed.filter((v) => v !== id) : [...closed, id],
                    )
                  }
                >
                  <ChevronRight
                    style={{ transform: hidden ? "" : "rotate(90deg)" }}
                  />
                </button>
              )}
              <button title={f?.path || id} onClick={() => open(id)}>
                {f ? <FileCode2 /> : <Folder />}
                <span>
                  {node.key ? child.name : "Pp · " + child.name.slice(0, 8)}
                </span>
                {f?.deleted ? (
                  "Deleted"
                ) : job && job.state !== "COMPLETED" ? (
                  <small>{job.state}</small>
                ) : null}
                <Counts items={current(fs)} />
              </button>
            </div>
            {!hidden && <div className="indent">{branches(child)}</div>}
          </div>
        );
      });
  }
  const explorer = (
    <>
      <input
        type="search"
        placeholder="Filter paths…"
        value={search}
        onChange={(e) => filter(e.target.value)}
      />
      <div className="row">
        <button onClick={() => fold([])}>Expand all</button>
        <button
          onClick={() =>
            fold([...tree(all).children.values()].map((n) => n.key))
          }
        >
          Collapse all
        </button>
      </div>
      {files.error?.message ||
        (!all.length ? (
          <p>
            {files.isPending
              ? "Loading…"
              : "No files received. Pair Pp in Connection & Providers, then save a monitored file."}
          </p>
        ) : (
          branches(
            tree(
              all.filter((f) =>
                f.path.toLowerCase().includes(search.toLowerCase()),
              ),
            ),
          )
        ))}
    </>
  );
  const options = history.data?.map((s) => (
    <option value={s.revision} key={s.revision}>
      {displayRevision(s.revision)} · {s.path}
    </option>
  ));
  const viewer = file ? (
    <div className="column fill">
      <div className="pad stack">
        <b>
          {file.path} · {displayRevision(version)}
        </b>
        <div className="row wrap">
          <select
            aria-label="Source revision"
            value={revision}
            onChange={(e) => open(key, +e.target.value)}
          >
            <option value="0">Latest</option>
            {options}
          </select>
          <select
            aria-label="Compare with"
            value={compare}
            onChange={(e) => diff(+e.target.value)}
          >
            <option value="0">Compare with…</option>
            {options}
          </select>
          {page > 0 && <button onClick={() => next(page - 1)}>Newer</button>}
          {history.data?.length === 50 && (
            <button onClick={() => next(page + 1)}>Older</button>
          )}
          <button
            title="Copy path"
            onClick={() => navigator.clipboard.writeText(file.path)}
          >
            <Copy />
          </button>
        </div>
        <small title={source.data?.digest}>
          {source.data?.path} · {source.data?.digest?.slice(0, 12)} · Read only
        </small>
        {history.error?.message ||
          source.error?.message ||
          original.error?.message}
      </div>
      <div className="fill">
        {source.data && (
          <Suspense fallback="Opening editor…">
            <Source
              key={[
                key,
                version,
                line,
                endLine,
                compare,
                original.data?.revision,
              ].join(":")}
              source={source.data}
              original={original.data}
              line={line}
              endLine={endLine}
              select={select}
            />
          </Suspense>
        )}
      </div>
    </div>
  ) : (
    <div className="pad stack">
      <h2>
        {key
          ? key.split("/").slice(1).join("/") || "Integration"
          : "Project source"}
      </h2>
      <p>
        {group.length} files · {active.length} open findings
      </p>
      <div className="row">
        <Counts items={active} />
      </div>
      {group.length > 0 && (
        <div className="row wrap">
          <strong>Recent uploads</strong>
          <button
            className="push"
            title="Hide current uploads. Files and history are kept."
            disabled={!uploads.length}
            onClick={() =>
              clear({
                ...cleared,
                ...Object.fromEntries(group.map((f) => [f.id, f.revision])),
              })
            }
          >
            Clear
          </button>
          {uploads.length < group.length && (
            <button
              onClick={() =>
                clear(
                  Object.fromEntries(
                    Object.entries(cleared).filter(
                      ([id]) => !group.some((f) => f.id === id),
                    ),
                  ),
                )
              }
            >
              Show all
            </button>
          )}
        </div>
      )}
      {uploads.map((f) => (
        <button className="upload" key={f.id} onClick={() => open(f.id)}>
          {f.path}
        </button>
      ))}
      {!group.length && (
        <p>Select a received file to inspect its source and revisions.</p>
      )}
    </div>
  );
  function card(f: Row, focused = false) {
    return (
      <article className="issueCard" key={issueKey(f)}>
        <Evidence f={f} />
        <h3>{f.problem || f.title}</h3>
        <button className="link" onClick={() => showIssue(f)}>
          Open {locationOf(f)}
        </button>
        {excerpt(f) && <pre>{excerpt(f)}</pre>}
        <strong>Why this matters</strong>
        <p>{f.explanation || f.rootCauseHypothesis || f.description}</p>
        {f.triggeringConditions && <p>When: {f.triggeringConditions}</p>}
        <p>{f.consequences || f.potentialConsequences}</p>
        <strong>Suggested fix</strong>
        <p>{f.solution || f.mitigation}</p>
        {f.suggestedCode && (
          <details>
            <summary>Suggested code</summary>
            <pre>{f.suggestedCode}</pre>
          </details>
        )}
        <button className="primary" onClick={() => showIssue(f, true)}>
          Ask about this finding
        </button>
        {focused && (
          <div className="stack">
            <strong>Connected files</strong>
            {!atOrigin && (
              <button
                onClick={() => open(f.fileId, revOf(f), first(f), false, true)}
              >
                Return to finding
              </button>
            )}
            {related.length === 0 && (
              <small>
                {links.isFetching
                  ? "Loading references..."
                  : links.isError
                    ? "References unavailable"
                    : "No references reported for this revision."}
              </small>
            )}
            {related.map((r, i) => (
              <button
                key={i}
                disabled={!r.target}
                onClick={() =>
                  open(
                    r.target.id,
                    r.target.revision,
                    r.startLine || 0,
                    false,
                    true,
                  )
                }
              >
                {r.reverse ? "Uses " : "Referenced by "}
                {r.dependentPath} {r.startLine ? "L" + r.startLine : ""}{" "}
                {r.caller} {!r.target && "(not synced)"}
              </button>
            ))}
            <button
              onClick={() => {
                chooseIssue("");
                ask(false);
                open("");
                hide([0, 3, 4]);
                expand(-1);
              }}
            >
              All project findings
            </button>
          </div>
        )}
        <Details
          label="Confidence and citations"
          data={{
            confidence: f.confidence,
            citations: f.citations || f.documentationCitations,
            tests: f.recommendedTests,
          }}
        />
        <button
          onClick={() =>
            a.run(() =>
              api(
                f.riskId
                  ? base +
                      "/risks/" +
                      f.riskId +
                      "/resolution?revision=" +
                      f.revision
                  : "/reviews/" +
                      f.reviewId +
                      "/findings/" +
                      f.id +
                      "/resolution?resolved=true",
                "PUT",
              ),
            )
          }
        >
          Mark resolved
        </button>
      </article>
    );
  }
  const analysis = (
    <div className="stack">
      <div className="row wrap">
        <strong>{active.length} open findings</strong>
        <Counts items={active} />
      </div>
      <small>
        {file
          ? "Revision " + displayRevision(version)
          : group.length + " files"}{" "}
        · Latest 100 reviews ·{" "}
        {risks.data?.length === 5000
          ? "Risk history truncated"
          : "Reported risks"}
      </small>
      {reviews.error?.message || risks.error?.message || result.error?.message}
      {selected && <small>Selected finding / {locationOf(selected)}</small>}
      {selected && card(selected, true)}
      <div className="row wrap">
        <select
          value={severity}
          aria-label="Severity"
          onChange={(e) => {
            limit(e.target.value);
            chooseIssue("");
            ask(false);
          }}
        >
          <option value="">All levels ({active.length})</option>
          {levels.map((l) => (
            <option key={l} value={l}>
              {l} ({active.filter((f) => levelOf(f) === l).length})
            </option>
          ))}
        </select>
        <input
          type="search"
          value={query}
          placeholder="Filter findings..."
          onChange={(e) => {
            find(e.target.value);
            chooseIssue("");
            ask(false);
          }}
        />
      </div>
      {!filtered.length && !selected && (
        <div className="emptyIssues">
          <b>
            {reviews.isLoading || risks.isLoading
              ? "Loading findings..."
              : "No " +
                (severity ? severity + " " : "") +
                "findings" +
                (query ? " match your search" : " in this view")}
          </b>
          <p>
            {active.length} open in{" "}
            {file ? file.path : key ? "this folder" : "this project"}. Review
            summaries are listed separately.
          </p>
          {(severity || query) && (
            <button
              onClick={() => {
                find("");
                limit("");
              }}
            >
              Clear filters
            </button>
          )}
          {key && (
            <button onClick={() => open("")}>View project findings</button>
          )}
        </div>
      )}
      {filtered.filter((f) => f !== selected).map((f) => card(f))}
      {file && !file.deleted && version === file.revision && (
        <>
          <select
            aria-label="Review mode"
            value={mode}
            onChange={(e) => choose(e.target.value)}
          >
            {"QUICK_REVIEW DEEP_REVIEW SECURITY_REVIEW PERFORMANCE_REVIEW ARCHITECTURE_REVIEW IMPACT_ANALYSIS CODE_EXPLANATION"
              .split(" ")
              .map((m) => (
                <option key={m}>{m}</option>
              ))}
          </select>
          <div className="row wrap">
            <button
              className="primary"
              disabled={a.busy}
              onClick={() =>
                a.run(
                  () => api(base + "/reviews", "POST", { fileId: key, mode }),
                  "Requested",
                )
              }
            >
              Run review
            </button>
            {[false, true].map((aiReasoning) => (
              <button
                key={String(aiReasoning)}
                disabled={a.busy}
                onClick={() =>
                  a.run(
                    async () =>
                      report(
                        (
                          await api(base + "/impact-analysis", "POST", {
                            fileId: key,
                            maxDepth: 3,
                            maxEdges: 100,
                            aiReasoning,
                          })
                        ).id,
                      ),
                    "Requested",
                  )
                }
              >
                {aiReasoning ? "AI impact" : "Analyze risks"}
              </button>
            ))}
          </div>
        </>
      )}
      {a.notice}
      {result.data && (
        <Details label={"Impact · " + result.data.state} data={result.data} />
      )}
      {comparison.data && (
        <Details label="Risk changes" data={comparison.data} />
      )}
      {comparison.error?.message}
      <details>
        <summary>Reviews ({matching.length})</summary>
        {matching.map((r) => (
          <article key={r.id}>
            <details>
              <summary>
                <b>{group.find((f) => f.id === r.fileId)?.path}</b> &middot;{" "}
                {r.state.toLowerCase().replaceAll("_", " ")}
              </summary>
              <small>
                {r.reviewMode.toLowerCase().replaceAll("_", " ")} · {r.state}
              </small>
              <p>
                {r.result?.summary ||
                  r.failure?.toLowerCase().replaceAll("_", " ")}
              </p>
              {r.state === "FAILED" && (
                <button
                  onClick={() =>
                    a.run(() => api("/reviews/" + r.id + "/retry", "POST"))
                  }
                >
                  Retry
                </button>
              )}
              {r.result && (
                <Details
                  label="Review evidence"
                  data={{ ...r.result, findings: undefined }}
                />
              )}
            </details>
          </article>
        ))}
      </details>
      {deps.data && (
        <details>
          <summary>Dependencies · latest</summary>
          {deps.data.references?.length > 0 && (
            <Graph file={file!} refs={deps.data.references} />
          )}
          <Details data={deps.data} label="Symbols & references" />
        </details>
      )}
      <details>
        <summary>Review &amp; risk history</summary>
        {entries
          .filter((r) => group.some((f) => f.id === r.fileId))
          .map((r) => (
            <details key={r.id}>
              <summary>
                {group.find((f) => f.id === r.fileId)?.path} /{" "}
                {displayRevision(r.requestedRevision)} / {r.state}
              </summary>
              <p>{r.result?.summary || r.failure || r.reviewMode}</p>
              <button onClick={() => open(r.fileId, r.requestedRevision)}>
                Open reviewed revision
              </button>
            </details>
          ))}
        {(risks.data || [])
          .filter((r) => group.some((f) => f.id === r.fileId))
          .map((r) => (
            <details key={r.riskId}>
              <summary>
                {r.severity} / {r.changedFile} / {r.title}
              </summary>
              <p>{r.rootCauseHypothesis}</p>
              <p>{r.mitigation}</p>
              <button onClick={() => open(r.fileId, revOf(r), first(r))}>
                Open evidence
              </button>
            </details>
          ))}
      </details>
    </div>
  );
  const [hidden, setHidden] = useView<number[]>(base, "Workbench.hidden", []),
    [full, expand] = useView(base, "Workbench.full", innerWidth < 900 ? 0 : -1),
    [bottom, dock] = useView(base, "Workbench.bottom", false);
  const [collapsed, collapse] = useView(base, "Workbench.railCollapsed", false);
  const [withGraph, showGraph] = useView(base, "Workbench.graphVisible", false);
  function hide(indices: number[]) {
    setHidden(indices.filter((i) => i !== 4));
    showGraph(!indices.includes(4));
  }
  const visible = layout(hidden, full, withGraph);
  const [generation, reset] = useState(0);
  function toggle(i: number) {
    const next = visible.includes(i)
      ? visible.filter((n) => n !== i)
      : [...visible, i];
    if (!next.length) return;
    hide(names.map((_, index) => index).filter((n) => !next.includes(n)));
    expand(-1);
    if (i === 3) dock(false);
  }
  const panes = [
    explorer,
    viewer,
    analysis,
    <Chat
      base={base}
      attachment={attachment}
      detach={() => ask(false)}
      context={scope(file, version)}
      files={all}
      quote={quote ? "[" + file?.path + " r" + version + "]\n" + quote : ""}
    />,
    <FileGraph
      base={base}
      files={all}
      open={(id) => {
        open(id);
        if (!visible.includes(1)) toggle(1);
      }}
    />,
  ];
  function panel(i: number) {
    const Icon = icons[i];
    return (
      <Panel
        id={names[i]}
        key={i}
        defaultSize={
          below && i === 3
            ? "34%"
            : visible.length === 4 && !below && !visible.includes(4)
              ? [18, 32, 25, 25][i] + "%"
              : undefined
        }
        minSize="12%"
      >
        <section className="column pane">
          <div className="row title">
            <Icon />
            {names[i]}
            {i === 1 && key && (
              <button
                onClick={() => {
                  remember(trail.slice(0, -1));
                  const prev = trail.at(-1);
                  open(
                    prev?.[0] || "",
                    prev?.[1],
                    prev?.[2],
                    true,
                    !!selected && prev?.[0] === selected.fileId,
                  );
                }}
              >
                &larr; Back
              </button>
            )}
            <button
              className="push"
              title={full === i ? "Restore" : "Maximize"}
              onClick={() => expand(full === i ? -1 : i)}
            >
              {full === i ? <Minimize2 /> : <Maximize2 />}
            </button>
          </div>
          <div
            className={"scroll fill " + (i % 2 || i === 4 ? "column" : "pad")}
          >
            {panes[i]}
          </div>
        </section>
      </Panel>
    );
  }
  const below = bottom && visible.includes(3) && visible.length > 1,
    keySize = viewKey(base, "layout." + visible.join("") + below);
  const main = (
    <Group
      key={keySize + generation}
      defaultLayout={
        JSON.parse(sessionStorage.getItem(keySize) || "null") || undefined
      }
      onLayoutChanged={(l) =>
        sessionStorage.setItem(keySize, JSON.stringify(l))
      }
    >
      {visible
        .filter((i) => !below || i !== 3)
        .map((i, index) => (
          <Fragment key={i}>
            {index > 0 && <Separator />}
            {panel(i)}
          </Fragment>
        ))}
    </Group>
  );
  return (
    <>
      <div className="desk fill">
        <aside
          className={collapsed ? "rail compactRail" : "rail"}
          aria-label="Workspace panels"
        >
          <div className="railHeading">
            <strong>Panels</strong>
            <button
              title={collapsed ? "Expand sidebar" : "Collapse sidebar"}
              aria-expanded={!collapsed}
              onClick={() => collapse(!collapsed)}
            >
              {collapsed ? <PanelLeftOpen /> : <PanelLeftClose />}
            </button>
          </div>
          {names.map((name, i) => {
            const Icon = icons[i],
              active = visible.includes(i);
            const action = (active ? "Remove " : "Add ") + name;
            return (
              <div className="railRow" key={name}>
                <button
                  title={"Focus " + name}
                  aria-label={name}
                  aria-pressed={active}
                  onClick={() => expand(i)}
                >
                  <Icon />
                  <span>{name}</span>
                </button>
                <button
                  title={action}
                  aria-label={action}
                  disabled={active && visible.length === 1}
                  onClick={() => toggle(i)}
                >
                  {active ? <Minus /> : <Plus />}
                </button>
              </div>
            );
          })}
          <small>Use + to split</small>
          <button
            title="Show all panels"
            onClick={() => {
              hide([]);
              expand(-1);
              dock(false);
            }}
          >
            <Columns3 />
            <span>Show all</span>
          </button>
          <button
            title="Dock chat"
            aria-pressed={bottom}
            onClick={() => {
              if (!visible.includes(3)) toggle(3);
              else if (visible.length === 1) {
                hide([]);
                expand(-1);
              }
              dock(!below);
            }}
          >
            <PanelBottom />
            <span>Dock chat</span>
          </button>
          <button
            title="Reset layout"
            onClick={() => {
              clearViews(base, "layout.");
              collapse(false);
              hide([4]);
              dock(false);
              expand(-1);
              reset(generation + 1);
            }}
          >
            <RotateCcw />
            <span>Reset layout</span>
          </button>
        </aside>
        <div
          className="panels fill"
          style={{ minWidth: (visible.length - Number(below)) * 225 }}
        >
          {below ? (
            <Group
              orientation="vertical"
              defaultLayout={
                JSON.parse(
                  sessionStorage.getItem(keySize + ".vertical") || "null",
                ) || undefined
              }
              onLayoutChanged={(l) =>
                sessionStorage.setItem(keySize + ".vertical", JSON.stringify(l))
              }
            >
              <Panel id="top">{main}</Panel>
              <Separator />
              {panel(3)}
            </Group>
          ) : (
            main
          )}
        </div>
      </div>
      <footer>
        {" "}
        {progress.data?.pending != null ? (
          <small role="status" className="queue">
            {progress.data.pending > 0 && (
              <progress aria-label="Review queue" />
            )}
            {progress.data.pending} reviews pending &middot;{" "}
            {progress.data.files} files
          </small>
        ) : progress.isError ? (
          <small>Review count unavailable</small>
        ) : null}
        {all.length} files　 /　 {current(all).length} findings　 /　{" "}
        {file?.path || "Project"} {version ? " · r" + version : ""}
      </footer>
    </>
  );
}
