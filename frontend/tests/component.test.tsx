// @vitest-environment jsdom
import { it, expect, vi, afterEach } from "vitest";
import { cleanup, render, screen } from "@testing-library/react";
import { tree, findings, scope, layout } from "../src/model";
import { Evidence } from "../src/Workbench";
import { settings, presets, priorities } from "../src/Settings";
import { request, api, session, events } from "../src/api";
afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  session();
});
const file = {
  id: "a",
  integrationId: "i",
  path: "src/Test.java",
  revision: 3,
};
it("partitions nested paths by integration", () => {
  const root = tree([file, { ...file, integrationId: "j" }]);
  expect(root.children.size).toBe(2);
  expect(root.children.get("i").children.get("src").files).toEqual([file]);
});
it("retains history and deduplicates repeated identities", () => {
  const f = { identity: "one", revision: 2, fileId: "a" };
  expect(
    findings([], [f, f, { ...f, revision: 1 }, { ...f, fileId: "b" }]),
  ).toHaveLength(3);
  expect(findings([], [{ ...f, resolvedAtRevision: 3 }, f])).toHaveLength(0);
});
it("distinguishes severity from evidence and escapes content", () => {
  render(
    <Evidence
      f={{
        severity: "HIGH",
        category: "<img src=x>",
        evidenceClassification: "POTENTIAL",
      }}
    />,
  );
  expect(screen.getByText("HIGH")).toBeTruthy();
  expect(screen.getByText(/POTENTIAL/).textContent).toContain("<img");
  expect(document.images.length).toBe(0);
});
it("supports hiding and maximizing panels", () => {
  expect(layout([0], -1)).toEqual([1, 2, 3]);
  expect(layout([], 2)).toEqual([2]);
});
it("never attaches current code for historical revisions or deleted files", () => {
  expect(scope(file, 2).fileId).toBeUndefined();
  expect(scope({ ...file, deleted: true }).fileId).toBeUndefined();
  expect(scope(file, 3).revision).toBe(3);
});
it("offers only supported embedding presets", () => {
  expect(presets.GROQ[2]).toBeUndefined();
  expect(presets.CLAUDE[2]).toBeUndefined();
  expect(presets.OLLAMA[2]).toBeTruthy();
});
it("keeps saved keys unless replaced and omits embedding generation settings", () => {
  const form = new FormData();
  expect(settings(form, false)).not.toHaveProperty("apiKey");
  form.set("key", "replacement");
  expect(settings(form, false).apiKey).toBe("replacement");
  expect(settings(form, false)).not.toHaveProperty("temperature");
});
it("offers all priority states", () =>
  expect(priorities).toEqual(["HIGH", "NORMAL", "LOW", "DISABLED"]));
it("uses one rotating refresh for simultaneous expired requests", async () => {
  session({ accessToken: "old", refreshToken: "one" });
  const mock = vi.fn(async (path, opts) =>
    path.endsWith("refresh")
      ? Response.json({ accessToken: "new", refreshToken: "two" })
      : opts.headers.Authorization === "Bearer new"
        ? Response.json([])
        : new Response(null, { status: 401 }),
  );
  vi.stubGlobal("fetch", mock);
  await Promise.all([api("/projects"), api("/projects")]);
  expect(
    mock.mock.calls.filter(([url]) => url.endsWith("refresh")),
  ).toHaveLength(1);
  expect(sessionStorage.getItem("pilot.refresh")).toBe("two");
});
it("discards responses after logout", async () => {
  vi.stubGlobal("fetch", async () => Response.json([]));
  const pending = request("/projects");
  session();
  await expect(pending).rejects.toThrow("Session changed");
});
it("does not surface backend body in failures", async () => {
  vi.stubGlobal(
    "fetch",
    async () => new Response("sensitive", { status: 403 }),
  );
  await expect(api("/projects")).rejects.toThrow(
    /^403 · Access denied by project or network policy.$/,
  );
});
it("ignores unfinished SSE frames", async () => {
  const fn = vi.fn();
  await events(
    new Response(
      'event:delta\ndata:{"text":"x"}\n\nevent:done\ndata:{"saved":true}',
    ),
    fn,
  );
  expect(fn).toHaveBeenCalledTimes(1);
  expect(fn.mock.calls[0][0]).toBe("delta");
});
import { renderHook, act } from "@testing-library/react";
import { clearViews, useView, viewKey } from "../src/viewState";
it("restores a project view on remount and clears it on logout", () => {
  const open = (id: string) => renderHook(() => useView(id, "file", ""));
  const a = open("alpha");
  act(() => a.result.current[1]("counter"));
  a.unmount();
  expect(open("beta").result.current[0]).toBe("");
  expect(open("alpha").result.current[0]).toBe("counter");
  session();
  expect(open("alpha").result.current[0]).toBe("");
});
it("isolates cleanup and recovers malformed session data", () => {
  sessionStorage.setItem(viewKey("a", "layout"), "bad json");
  expect(
    renderHook(() => useView("a", "layout", [1])).result.current[0],
  ).toEqual([1]);
  sessionStorage.setItem(viewKey("ab", "layout"), "2");
  clearViews("a");
  expect(sessionStorage.getItem(viewKey("a", "layout"))).toBeNull();
  expect(sessionStorage.getItem(viewKey("ab", "layout"))).toBe("2");
});
