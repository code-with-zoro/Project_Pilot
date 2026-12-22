import { clearViews } from "./viewState";
import { useEffect, useRef, useState } from "react";
import { useQuery, useQueryClient } from "@tanstack/react-query";
export type Row = Record<string, any>;
let access = "",
  epoch = 0,
  refresh: Promise<void> | undefined;
export function session(tokens?: Row, email = "") {
  clearViews();
  epoch++;
  access = tokens?.accessToken || "";
  refresh = undefined;
  if (tokens) {
    sessionStorage.setItem("pilot.refresh", tokens.refreshToken);
    sessionStorage.setItem("pilot.email", email);
  } else {
    sessionStorage.removeItem("pilot.refresh");
    sessionStorage.removeItem("pilot.email");
  }
  window.dispatchEvent(new Event("session"));
}
function describe(code: number) {
  return (
    (
      {
        400: "Check the input and policy limits.",
        401: "Sign in again or check your credentials.",
        403: "Access denied by project or network policy.",
        404: "Item unavailable or expired.",
        409: "Conflict. Refresh and check the current state.",
        413: "File too large.",
        422: "Input could not be processed.",
        429: "Rate or usage limit reached. Try later.",
      } as Row
    )[code] || "Request failed. Check service health and configuration."
  );
}
export async function request(
  path: string,
  method = "GET",
  data?: unknown,
  signal?: AbortSignal,
  headers: Row = {},
  retry = true,
): Promise<Response> {
  const own = epoch,
    auth = path.startsWith("/auth/"),
    form = data instanceof FormData;
  const sent = access;
  const res = await fetch("/api/v1" + path, {
    method,
    signal,
    cache: "no-store",
    redirect: "error",
    headers: {
      ...headers,
      ...(!auth && access ? { Authorization: "Bearer " + access } : {}),
      ...(!form && data ? { "Content-Type": "application/json" } : {}),
    },
    body: form ? data : JSON.stringify(data),
  });
  if (own !== epoch) throw Error("Session changed");
  if (res.status === 401 && !auth && retry) {
    if (sent === access)
      await (refresh ??= api("/auth/refresh", "POST", {
        refreshToken: sessionStorage.getItem("pilot.refresh"),
      })
        .then((t) => {
          if (epoch === own) {
            access = t.accessToken;
            sessionStorage.setItem("pilot.refresh", t.refreshToken);
          }
        })
        .catch((e) => {
          if (own === epoch) session();
          throw e;
        })
        .finally(() => {
          if (epoch === own) refresh = undefined;
        }));
    if (own !== epoch) throw Error("Session ended");
    return request(path, method, data, signal, headers, false);
  }
  if (!res.ok) throw Error(res.status + " · " + describe(res.status));
  return res;
}
export async function api(...args: Parameters<typeof request>): Promise<any> {
  const raw = await (await request(...args)).text();
  return raw ? JSON.parse(raw) : null;
}
export function useData<T = Row[]>(
  path: string,
  interval = 0,
  revision?: number,
) {
  return useQuery<T>({
    queryKey: [path, revision],
    enabled: !!path,
    queryFn: ({ signal }) => api(path, "GET", undefined, signal),
    refetchInterval: interval || false,
    staleTime: revision ? Infinity : 5000,
  });
}
export function useAction() {
  const cache = useQueryClient(),
    [note, set] = useState(""),
    [busy, wait] = useState(false);
  async function run(fn: () => Promise<unknown>, success = "Saved") {
    wait(true);
    set("");
    try {
      await fn();
      set(success);
      void cache.invalidateQueries({ predicate: (q) => !q.queryKey[1] });
    } catch (e) {
      set(e instanceof Error ? e.message : "Operation failed");
    } finally {
      wait(false);
    }
  }
  return {
    run,
    busy,
    notice: <small role="status">{busy ? "Working…" : note}</small>,
  };
}
function Notes({ data }: { data: unknown }) {
  if (data == null) return <small>No information available</small>;
  if (typeof data !== "object")
    return (
      <span className="text">
        {typeof data === "boolean" ? (data ? "Yes" : "No") : String(data)}
      </span>
    );
  const rows = Object.entries(data).filter(
    ([k, v]) =>
      v != null &&
      !/apiKey|^token$|password|authorization|secret|^id$/i.test(k) &&
      (!Array.isArray(v) || v.length),
  );
  return rows.length ? (
    <div className="notes">
      {rows.map(([k, v]) => {
        const name = Array.isArray(data)
          ? "Item " + (+k + 1)
          : k
              .replace(/([a-z])([A-Z])/g, "$1 $2")
              .replace(/_/g, " ")
              .replace(/^./, (c) => c.toUpperCase());
        return typeof v === "object" ? (
          <Details
            key={k}
            label={name + (Array.isArray(v) ? " (" + v.length + ")" : "")}
            data={v}
          />
        ) : (
          <div key={k}>
            <strong>{name}</strong>
            <Notes data={v} />
          </div>
        );
      })}
    </div>
  ) : (
    <small>No details available</small>
  );
}
export function Details({
  data,
  label = "Details",
}: {
  data: unknown;
  label?: string;
}) {
  return (
    <details>
      <summary>{label}</summary>
      <Notes data={data} />
    </details>
  );
}
export async function events(
  response: Response,
  callback: (kind: string, data: Row, id?: string) => void,
) {
  let buf = "";
  const stream = response
    .body!.pipeThrough(new TextDecoderStream())
    .getReader();
  try {
    while (true) {
      const { value, done } = await stream.read();
      if (done) break;
      buf += value;
      const parts = buf.split(/\r?\n\r?\n/);
      buf = parts.pop()!;
      for (const part of parts) {
        const fields = part.split(/\r?\n/),
          read = (k: string) =>
            fields
              .filter((l) => l.startsWith(k + ":"))
              .map((l) => l.slice(k.length + 1).trimStart())
              .join("\n");
        if (read("data"))
          callback(read("event"), JSON.parse(read("data")), read("id"));
      }
    }
  } finally {
    await stream.cancel();
  }
}
export function useLive(base: string) {
  const [live, set] = useState("Connecting"),
    cache = useQueryClient();
  useEffect(() => {
    if (!base) return;
    const c = new AbortController();
    let cursor = "",
      n = 0,
      timer: number,
      pending = 0;
    const update = () => {
      if (!pending)
        pending = window.setTimeout(() => {
          pending = 0;
          void cache.invalidateQueries({ predicate: (q) => !q.queryKey[1] });
        }, 450);
    };
    async function open() {
      try {
        const response = await request(
          base + "/events/stream",
          "GET",
          undefined,
          c.signal,
          cursor ? { "Last-Event-ID": cursor } : {},
        );
        set("Live");
        update();
        await events(response, (_, data, id) => {
          n = 0;
          if (id) cursor = id;
          update();
        });
      } catch {}
      if (c.signal.aborted) return;
      set("Reconnecting");
      update();
      timer = window.setTimeout(open, Math.min(30000, 1500 * 2 ** n++));
    }
    void open();
    return () => {
      c.abort();
      clearTimeout(timer);
      clearTimeout(pending);
    };
  }, [base, cache]);
  return live;
}
export function useAbort() {
  const ref = useRef<AbortController | null>(null);
  useEffect(() => () => ref.current?.abort(), []);
  return ref;
}
