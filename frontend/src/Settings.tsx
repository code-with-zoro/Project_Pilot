import { DraftForm } from "./DraftForm";
import { clearViews, useView } from "./viewState";
import { useState } from "react";
import { api, Row, Details, useData, useAction } from "./api";
type Props = { base: string };
export const presets: Record<string, string[]> = {
  OLLAMA: ["http://127.0.0.1:11434", "llama3.2", "nomic-embed-text"],
  LOCAL_OPENAI: ["http://127.0.0.1:1234/v1", "local-model", "local-embedding"],
  OPENAI: [
    "https://api.openai.com/v1",
    "gpt-4o-mini",
    "text-embedding-3-small",
  ],
  GEMINI: [
    "https://generativelanguage.googleapis.com/v1beta/openai",
    "gemini-3.5-flash-lite",
    "gemini-embedding-001",
  ],
  CLAUDE: ["https://api.anthropic.com/v1", "claude-sonnet-4-5"],
  GROQ: ["https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"],
};
export function settings(data: FormData, chat: boolean) {
  const get = (k: string) => String(data.get(k) || "").trim();
  return {
    model: get("model"),
    timeoutSeconds: +get("timeout"),
    ...(get("key") && { apiKey: get("key") }),
    ...(get("url") && { baseUrl: get("url") }),
    ...(chat && {
      maxTokens: +get("max"),
      ...(get("temp")
        ? { temperature: +get("temp") }
        : { clearTemperature: true }),
    }),
  };
}
function Providers({ base }: Props) {
  const projectId = base.split("/")[2],
    providers = useData("/providers?projectId=" + projectId),
    policy = useData<Row>(base + "/ai-policy");
  const [selection, set] = useView<Row>(base, "provider.selection", {}),
    [test, probe] = useState<Row>(),
    a = useAction();
  const edit = selection.id
    ? providers.data?.find((p) => p.id === selection.id) || {}
    : selection;
  const provider = edit.provider || "OLLAMA",
    purpose = edit.purpose || "CHAT",
    chat = purpose === "CHAT",
    local = ["OLLAMA", "LOCAL_OPENAI"].includes(provider),
    preset = presets[provider],
    draft = "provider." + (edit.id || provider + "." + purpose);
  if (selection.id && !edit.id)
    return (
      <section>
        Loading provider or configuration unavailable.{" "}
        <button onClick={() => set({})}>Add provider</button>
      </section>
    );
  function cancel() {
    clearViews(base, "form." + draft);
    set({});
  }
  return (
    <section className="stack">
      <h2>AI providers</h2>
      <label>
        Network policy
        <select
          value={policy.data?.mode || ""}
          disabled={!policy.data}
          onChange={(e) => {
            const mode = e.target.value;
            if (
              confirm(
                "Apply " +
                  mode +
                  "? Hosted mode permits sending context externally. Local modes deselect hosted providers.",
              )
            )
              a.run(() => api(base + "/ai-policy", "PUT", { mode }));
          }}
        >
          {["OFFLINE", "LOCAL_WITH_DOCS", "HOSTED"].map((v) => (
            <option key={v}>{v}</option>
          ))}
        </select>
      </label>
      {policy.error?.message || providers.error?.message}
      {providers.data?.map((p) => (
        <article key={p.id}>
          <strong>
            {p.provider} · {p.model}
          </strong>
          <p>
            {p.purpose} · {p.selected ? "Selected" : "Inactive"} ·{" "}
            {p.hasKey ? "Key saved" : "No key"} ·{" "}
            {p.external ? "External" : "Loopback"}
          </p>
          <div className="row wrap">
            <button onClick={() => set({ id: p.id })}>Edit</button>
            <button
              disabled={a.busy}
              onClick={() => {
                if (
                  !p.external ||
                  confirm("Test this external model? Usage may be charged.")
                ) {
                  probe(undefined);
                  a.run(
                    async () =>
                      probe({
                        ...(await api("/providers/" + p.id + "/test", "POST")),
                        name: p.model,
                      }),
                    "Test finished",
                  );
                }
              }}
            >
              Test
            </button>
            <button
              disabled={p.selected}
              onClick={() =>
                a.run(() =>
                  api(base + "/provider", "PUT", { providerId: p.id }),
                )
              }
            >
              Select
            </button>
            <button
              onClick={() => {
                if (confirm("Delete this configuration?"))
                  a.run(async () => {
                    await api("/providers/" + p.id, "DELETE");
                    clearViews(base, "form.provider." + p.id);
                    if (edit.id === p.id) set({});
                  });
              }}
            >
              Delete
            </button>
          </div>
        </article>
      ))}
      {test && (
        <p>
          {test.name} · {test.connected ? "Connected" : "Unavailable"} ·{" "}
          {test.latencyMs} ms{" "}
          {test.dimensions && test.dimensions + " dimensions"}
        </p>
      )}
      <DraftForm
        base={base}
        draft={draft}
        fields={["url", "model", "temp", "max", "timeout"]}
        className="stack"
        key={edit.id || provider + purpose}
        onSubmit={(e) => {
          e.preventDefault();
          const form = e.currentTarget,
            data = settings(new FormData(form), chat);
          (form.elements.namedItem("key") as HTMLInputElement).value = "";
          a.run(async () => {
            await (edit.id
              ? api("/providers/" + edit.id, "PATCH", data)
              : api("/providers", "POST", {
                  projectId,
                  provider,
                  purpose,
                  settings: data,
                }));
            cancel();
          });
        }}
      >
        <h3>{edit.id ? "Edit provider" : "Add provider"}</h3>
        <div className="row">
          <label>
            Provider
            <select
              disabled={!!edit.id}
              value={provider}
              onChange={(e) => set({ provider: e.target.value })}
            >
              {Object.keys(presets).map((p) => (
                <option key={p}>{p}</option>
              ))}
            </select>
          </label>
          <label>
            Purpose
            <select
              disabled={!!edit.id}
              value={purpose}
              onChange={(e) => set({ provider, purpose: e.target.value })}
            >
              <option>CHAT</option>
              {preset[2] && <option>EMBEDDING</option>}
            </select>
          </label>
        </div>
        <label>
          Endpoint
          <input
            name="url"
            type="url"
            disabled={!local}
            defaultValue={edit.baseUrl || preset[0]}
            required
          />
        </label>
        <small>
          {local
            ? "Use loopback. The Docker backend routes local providers to the host."
            : "External processing requires HOSTED. Tests and inference may incur charges."}
        </small>
        <label>
          Model
          <input
            name="model"
            required
            defaultValue={edit.model || preset[chat ? 1 : 2]}
          />
        </label>
        <small>
          Suggested names only. Check model availability with your provider.
        </small>
        <label>
          API key
          <input
            name="key"
            autoComplete="new-password"
            type="password"
            required={!local && !edit.hasKey}
            placeholder={edit.hasKey ? "Blank keeps saved key" : "Enter key"}
          />
        </label>
        <div className="row">
          {chat && (
            <>
              <label>
                Temperature
                <input
                  type="number"
                  min="0"
                  max={provider === "CLAUDE" ? 1 : 2}
                  step="0.01"
                  name="temp"
                  defaultValue={edit.temperature ?? ""}
                />
              </label>
              <label>
                Max tokens
                <input
                  required
                  type="number"
                  min="1"
                  name="max"
                  defaultValue={edit.maxTokens || 1024}
                />
              </label>
            </>
          )}
          <label>
            Timeout (s)
            <input
              required
              type="number"
              min="1"
              max="120"
              name="timeout"
              defaultValue={edit.timeoutSeconds || 30}
            />
          </label>
        </div>
        <button className="primary" disabled={a.busy}>
          Save provider
        </button>
        {edit.id && (
          <button type="button" onClick={cancel}>
            Cancel edit
          </button>
        )}
      </DraftForm>
      {a.notice}
    </section>
  );
}
function Fields({
  data,
  path,
  base,
}: {
  data: Row;
  path: string;
  base: string;
}) {
  const a = useAction();
  return (
    <DraftForm
      base={base}
      draft={path}
      fields={Object.keys(data)}
      className="stack"
      key={JSON.stringify(data)}
      onSubmit={(e) => {
        e.preventDefault();
        const input = Object.fromEntries(
          Array.from(new FormData(e.currentTarget), ([k, v]) => [
            k,
            v === "" ? null : Number(v),
          ]),
        );
        a.run(async () => {
          await api(path, "PUT", input);
          clearViews(base, "form." + path);
        });
      }}
    >
      {Object.entries(data).map(([k, v]) => (
        <label key={k}>
          {k}
          <input type="number" step="any" name={k} defaultValue={v ?? ""} />
        </label>
      ))}
      <button>Save settings</button>
      {a.notice}
    </DraftForm>
  );
}
function Usage({ base }: Props) {
  const [expanded, expand] = useView<Record<string, boolean>>(
    base,
    "settings.expanded",
    {},
  );
  const param = "?projectId=" + base.split("/")[2],
    summary = useData<Row>("/usage/summary" + param, 30000),
    [page, set] = useView(base, "Settings.page", 0),
    usage = useData("/usage" + param + "&page=" + page);
  const memory = useData<Row>(base + "/memory"),
    retention = useData<Row>(base + "/retention"),
    a = useAction(),
    phrase = "ERASE " + base.split("/")[2];
  return (
    <section className="stack">
      <h2>Usage & privacy</h2>
      {summary.error?.message ||
        usage.error?.message ||
        memory.error?.message ||
        retention.error?.message}
      {summary.data && (
        <>
          <h3>{summary.data.requestsToday} requests today</h3>
          <p>
            {summary.data.chargedToday} tokens ·{" "}
            {summary.data.remainingToday ?? "—"} remaining today
          </p>
          <Details label="Cost & usage" data={summary.data} />
          <details
            open={!!expanded.limits}
            onToggle={(e) => {
              const open = e.currentTarget.open;
              expand((prev) => ({ ...prev, limits: open }));
            }}
          >
            <summary>Project limits</summary>
            <Fields
              base={base}
              path={"/usage/limits" + param}
              data={summary.data.limits}
            />
          </details>
        </>
      )}
      <Details label="Usage history" data={usage.data} />
      <div className="row">
        <button disabled={!page} onClick={() => set(page - 1)}>
          Previous
        </button>
        <button
          disabled={usage.data?.length !== 50}
          onClick={() => set(page + 1)}
        >
          Next
        </button>
      </div>
      {memory.data && (
        <details
          open={!!expanded.memory}
          onToggle={(e) => {
            const open = e.currentTarget.open;
            expand((prev) => ({ ...prev, memory: open }));
          }}
        >
          <summary>Project memory</summary>
          <p>{memory.data.summaryState}</p>
          <pre>{memory.data.summary}</pre>
          <DraftForm
            base={base}
            draft={"memory"}
            fields={["decisions"]}
            onSubmit={(e) => {
              e.preventDefault();
              const decisions = new FormData(e.currentTarget).get("decisions");
              a.run(async () => {
                await api(base + "/memory", "PUT", { decisions });
                clearViews(base, "form.memory");
              });
            }}
          >
            <label>
              Confirmed decisions
              <textarea name="decisions" defaultValue={memory.data.decisions} />
            </label>
            <button>Save decisions</button>
          </DraftForm>
        </details>
      )}
      {retention.data && (
        <details
          open={!!expanded.retention}
          onToggle={(e) => {
            const open = e.currentTarget.open;
            expand((prev) => ({ ...prev, retention: open }));
          }}
        >
          <summary>Retention & erasure</summary>
          <Fields
            base={base}
            path={base + "/retention"}
            data={retention.data}
          />
          <button
            onClick={() => {
              if (confirm("Permanently purge expired items?"))
                a.run(() => api(base + "/retention/purge", "POST"));
            }}
          >
            Purge expired
          </button>
          <button
            className="danger"
            onClick={() => {
              if (
                prompt(
                  "Permanently erase all project content. Type " + phrase,
                ) === phrase
              )
                a.run(async () => {
                  await api(
                    base + "/retention/purge",
                    "POST",
                    undefined,
                    undefined,
                    { "X-Erase-Project-Content": phrase },
                  );
                  clearViews(base);
                  location.reload();
                });
            }}
          >
            Erase project content
          </button>
        </details>
      )}
      {a.notice}
    </section>
  );
}
export function Connections({ base }: Props) {
  const path = base + "/integrations",
    links = useData(path, 20000),
    a = useAction(),
    [secret, set] = useState(""),
    [receipt, check] = useView(base, "receipt", ""),
    status = useData<Row>(
      receipt ? "/code-events/" + encodeURIComponent(receipt) : "",
    );
  const [replace, ask] = useState<Row>();
  const [issuedFor, identify] = useState("");
  async function issue(workspaceId: string) {
    set("");
    ask(undefined);
    if (!workspaceId) throw Error("Enter a workspace ID.");
    const existing = links.data?.find((l) => l.workspaceId === workspaceId);
    if (existing && !existing.revoked) {
      ask(existing);
      return;
    }
    try {
      const issued = await api(path, "POST", { workspaceId });
      identify(issued.connection.workspaceId);
      set(issued.token);
    } catch (error) {
      if (error instanceof Error && error.message.startsWith("409")) {
        const current = (await links.refetch()).data?.find(
          (l) => l.workspaceId === workspaceId,
        );
        if (current) {
          ask(current);
          return;
        }
      }
      if (error instanceof Error && error.message.startsWith("403"))
        throw Error(
          "Access denied. Sign in as the project owner and check the selected project.",
        );
      throw error;
    }
  }
  function rotate(link: Row) {
    a.run(async () => {
      const issued = await api(
        "/integrations/" + link.integrationId + "/rotate-token",
        "POST",
      );
      identify(issued.connection.workspaceId);
      set(issued.token);
      ask(undefined);
    }, "");
  }
  return (
    <div className="scroll fill">
      <main className="page">
        <h1>Connection & Providers</h1>
        <div className="grid">
          <section className="stack">
            <h2>VS Code · Pp</h2>
            <p>Backend origin</p>
            <code>{location.origin}</code>
            <p>Project ID</p>
            <code>{base.split("/")[2]}</code>
            <a href="#/docs">Installation & pairing guide →</a>
            <DraftForm
              base={base}
              draft={"pair"}
              fields={["workspaceId"]}
              className="stack"
              onSubmit={(e) => {
                e.preventDefault();
                const workspaceId = String(
                  new FormData(e.currentTarget).get("workspaceId") || "",
                ).trim();
                a.run(() => issue(workspaceId), "");
              }}
            >
              <label>
                Workspace ID
                <input
                  required
                  name="workspaceId"
                  maxLength={128}
                  readOnly={a.busy}
                  onInput={() => {
                    ask(undefined);
                    set("");
                  }}
                  placeholder="Paste the ID proposed by Pp"
                />
              </label>
              <button className="primary" disabled={a.busy}>
                Generate token
              </button>
            </DraftForm>
            {replace && (
              <article role="alert">
                <b>Workspace already registered</b>
                <p>
                  Replacing the token for {replace.workspaceId} disconnects the
                  current client. Reconnect VS Code with the new token. File
                  history stays intact.
                </p>
                <div className="row">
                  <button disabled={a.busy} onClick={() => ask(undefined)}>
                    Cancel
                  </button>
                  <button disabled={a.busy} onClick={() => rotate(replace)}>
                    Replace token
                  </button>
                </div>
              </article>
            )}
            {secret && (
              <article>
                <b>Copy now · shown once</b>
                <p>
                  Use this token with workspace <code>{issuedFor}</code> and the
                  project ID above.
                </p>
                <input
                  aria-label="Integration token"
                  type="password"
                  readOnly
                  value={secret}
                />
                <button
                  onClick={() =>
                    a.run(
                      () => navigator.clipboard.writeText(secret),
                      "Copied. Clear your clipboard after pairing.",
                    )
                  }
                >
                  Copy token
                </button>
                <button onClick={() => set("")}>Dismiss</button>
              </article>
            )}
            {a.notice}
            {links.error?.message}
            {links.data?.map((l) => (
              <article key={l.integrationId}>
                <h3>{l.workspaceId}</h3>
                <p>
                  {l.revoked ? "REVOKED" : l.connectionStatus} · Policy{" "}
                  {l.policyVersion}
                </p>
                <p>Heartbeat · {l.lastHeartbeat || "None"}</p>
                <p>Last event · {l.lastReceivedEvent || "None"}</p>
                <p>Expires · {l.expiresAt}</p>
                <Details data={l} label="Connection diagnostics" />
                <div className="row">
                  <button
                    disabled={a.busy}
                    onClick={() => {
                      set("");
                      if (l.revoked) a.run(() => issue(l.workspaceId), "");
                      else ask(l);
                    }}
                  >
                    {l.revoked ? "Reissue token" : "Rotate"}
                  </button>
                  {!l.revoked && (
                    <button
                      onClick={() => {
                        if (confirm("Revoke this integration?"))
                          a.run(async () => {
                            await api(
                              "/integrations/" + l.integrationId,
                              "DELETE",
                            );
                            set("");
                            ask(undefined);
                          });
                      }}
                    >
                      Revoke
                    </button>
                  )}
                </div>
              </article>
            ))}
            <DraftForm
              base={base}
              draft={"receipt"}
              fields={["id"]}
              onSubmit={(e) => {
                e.preventDefault();
                check(String(new FormData(e.currentTarget).get("id")));
              }}
            >
              <label>
                Event receipt
                <input name="id" required pattern="[a-fA-F0-9-]{36}" />
              </label>
              <button>Check event</button>
            </DraftForm>
            {status.error?.message}
            {status.data && <Details data={status.data} />}
          </section>
          <Providers base={base} />
          <Usage base={base} />
        </div>
      </main>
    </div>
  );
}
export const priorities = ["HIGH", "NORMAL", "LOW", "DISABLED"];
export function Knowledge({ base }: Props) {
  const path = base + "/documents",
    docs = useData(path, 12000),
    [web, toggle] = useView(base, "Settings.web", false),
    [hits, show] = useState<Row[]>(),
    a = useAction(),
    [query, filter] = useView(base, "Settings.query", "");
  return (
    <div className="scroll fill">
      <main className="page">
        <h1>Knowledge Base</h1>
        <div className="grid">
          <section className="stack">
            <h2>Add knowledge</h2>
            <div className="row">
              <button aria-pressed={!web} onClick={() => toggle(false)}>
                Upload
              </button>
              <button aria-pressed={web} onClick={() => toggle(true)}>
                Website
              </button>
            </div>
            <DraftForm
              base={base}
              draft={web ? "website" : "upload"}
              fields={[
                "source",
                "framework",
                "version",
                "language",
                "priority",
              ]}
              key={web ? "web" : "file"}
              className="stack"
              onSubmit={(e) => {
                e.preventDefault();
                const form = e.currentTarget,
                  data = new FormData(form),
                  source = data.get("source");
                data.delete("source");
                a.run(async () => {
                  if (web)
                    await api(path + "/url", "POST", {
                      ...Object.fromEntries(data),
                      urls: String(source).trim().split(/\s+/),
                    });
                  else {
                    if (!(source instanceof File) || source.size > 5242880)
                      throw Error("Choose a file up to 5 MiB");
                    const body = new FormData();
                    body.set("file", source);
                    await api(
                      path + "/upload?" + new URLSearchParams(data as any),
                      "POST",
                      body,
                    );
                  }
                  form.reset();
                  show(undefined);
                }, "Submitted");
              }}
            >
              {web ? (
                <label>
                  Approved HTTPS pages · up to 10
                  <textarea
                    required
                    name="source"
                    placeholder="One URL per line"
                  />
                </label>
              ) : (
                <label>
                  Document · up to 5 MiB
                  <input
                    required
                    type="file"
                    name="source"
                    accept=".pdf,.docx,.md,.txt,.html"
                  />
                </label>
              )}
              {["framework", "version", "language"].map((k) => (
                <label key={k}>
                  {k}
                  <input name={k} />
                </label>
              ))}
              <label>
                Priority
                <select name="priority" defaultValue="NORMAL">
                  {priorities.map((p) => (
                    <option key={p}>{p}</option>
                  ))}
                </select>
              </label>
              <button className="primary" disabled={a.busy}>
                {web ? "Add pages" : "Upload document"}
              </button>
            </DraftForm>
            {a.notice}
          </section>
          <section className="stack">
            <h2>Sources</h2>
            <input
              type="search"
              placeholder="Filter sources…"
              value={query}
              onChange={(e) => filter(e.target.value.toLowerCase())}
            />
            {docs.error?.message ||
              (!docs.data?.length && <p>No knowledge sources yet.</p>)}
            {docs.data
              ?.filter((d) => JSON.stringify(d).toLowerCase().includes(query))
              .map((d) => (
                <article key={d.id}>
                  <h3>{d.name || d.url}</h3>
                  <p>
                    {d.state} · {d.chunkCount} chunks · {d.framework}{" "}
                    {d.frameworkVersion}
                  </p>
                  <select
                    aria-label={"Priority " + d.name}
                    value={d.priority}
                    disabled={a.busy}
                    onChange={(e) => {
                      const priority = e.target.value;
                      show(undefined);
                      a.run(() =>
                        api("/documents/" + d.id + "/priority", "PUT", {
                          priority,
                        }),
                      );
                    }}
                  >
                    {priorities.map((p) => (
                      <option key={p}>{p}</option>
                    ))}
                  </select>
                  <Details label="Index details" data={d} />
                  <div className="row">
                    <button
                      onClick={() =>
                        a.run(() =>
                          api("/documents/" + d.id + "/reindex", "POST"),
                        )
                      }
                    >
                      Reindex
                    </button>
                    <button
                      onClick={() => {
                        if (
                          confirm(
                            "Delete source? This invalidates project reviews and assistant history.",
                          )
                        ) {
                          show(undefined);
                          a.run(async () => {
                            await api("/documents/" + d.id, "DELETE");
                            clearViews(base, "Chat.");
                          });
                        }
                      }}
                    >
                      Delete document
                    </button>
                  </div>
                </article>
              ))}
          </section>
          <section className="stack">
            <h2>Retrieval preview</h2>
            <p>
              Uses the selected embedding provider. Priority adjusts relevant
              matches. Disabled sources are excluded from new searches.
            </p>
            <DraftForm
              base={base}
              draft={"preview"}
              fields={["query"]}
              className="stack"
              onSubmit={(e) => {
                e.preventDefault();
                const query = new FormData(e.currentTarget).get("query");
                show(undefined);
                a.run(
                  async () =>
                    show(await api(path + "/preview", "POST", { query })),
                  "Preview complete",
                );
              }}
            >
              <textarea
                required
                maxLength={4000}
                name="query"
                placeholder="Search project knowledge…"
              />
              <button disabled={a.busy}>Preview retrieval</button>
            </DraftForm>
            {hits?.length === 0 && "No eligible matches"}
            {hits?.map((h, i) => (
              <article key={h.chunkId}>
                <b>
                  {i + 1} · {h.name}
                </b>
                <p>
                  {h.priority} · {h.freshness} · {h.section}
                </p>
                <pre>{h.body}</pre>
                <Details label="Citation" data={h} />
              </article>
            ))}
          </section>
        </div>
      </main>
    </div>
  );
}
