import { test, expect } from "@playwright/test";
import { resolve } from "node:path";
test("tab history, reload and project isolation", async ({ page }) => {
  page.setDefaultTimeout(9000);
  let sent = 0;
  let revoked = true,
    rotations = 0;
  const link = () => ({
    integrationId: "fixture",
    workspaceId: "workspace-42",
    revoked,
  });
  await page.route("**/*", async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path === "/" || /^\/(assets\/[\w.-]+|pilot.svg)$/.test(path))
      return route.fulfill({
        path: resolve("dist", path === "/" ? "index.html" : path.slice(1)),
      });
    if (path.endsWith("/integrations")) {
      if (route.request().method() === "POST") {
        if (!revoked) return route.fulfill({ status: 409 });
        revoked = false;
        return route.fulfill({
          json: { connection: link(), token: "fixture-one" },
        });
      }
      return route.fulfill({ json: [link()] });
    }
    if (path.endsWith("/rotate-token")) {
      rotations++;
      return route.fulfill({
        json: { connection: link(), token: "fixture-two" },
      });
    }
    if (path.endsWith("/f1/dependencies"))
      return route.fulfill({
        json: {
          referencedPaths: ["util.js"],
          references: [
            {
              dependentPath: "caller.js",
              startLine: 1,
              endLine: 1,
              evidenceRevision: 2,
              snippet: "call()",
            },
          ],
        },
      });
    if (path.endsWith("/f1/history/2"))
      return route.fulfill({
        json: {
          path: "sample.js",
          revision: 2,
          sourceText: "let x;\nx.run();",
        },
      });
    if (path.endsWith("/f2/history/7"))
      return route.fulfill({
        json: { path: "caller.js", revision: 7, sourceText: "call()" },
      });
    if (path.endsWith("/projects/b/file-links"))
      return route.fulfill({
        json: [{ dependency: "f1", callerPath: "caller.js", occurrences: 2 }],
      });
    if (path.includes("/projects/b/")) {
      if (path.endsWith("/files"))
        return route.fulfill({
          json: [
            {
              id: "f2",
              path: "caller.js",
              integrationId: "fixture",
              revision: 7,
            },
            {
              id: "f1",
              path: "sample.js",
              integrationId: "fixture",
              revision: 2,
            },
          ],
        });
      if (path.endsWith("/reviews/progress"))
        return route.fulfill({ json: { pending: 3, files: 2 } });
      if (path.endsWith("/reviews"))
        return route.fulfill({
          json: [
            {
              id: "r",
              fileId: "f1",
              requestedRevision: 2,
              state: "COMPLETED",
              reviewMode: "QUICK_REVIEW",
              result: {
                summary: "Check x",
                findings: [
                  {
                    id: "issue1",
                    filePath: "sample.js",
                    severity: "MEDIUM",
                    startLine: 2,
                    endLine: 2,
                    problem: "Missing check",
                    evidence: "x.run()",
                    explanation: "x is undefined",
                    solution: "Check x",
                  },
                ],
                contextManifest: { coverage: "Partial coverage" },
              },
            },
          ],
        });
      if (path.endsWith("/conversations"))
        return route.fulfill({ json: [{ id: "thread", title: "Test" }] });
    }
    if (
      path.endsWith("/providers") &&
      route.request().url().includes("projectId=b")
    )
      return route.fulfill({
        json: [
          {
            id: "m",
            purpose: "CHAT",
            provider: "GEMINI",
            model: "test",
            selected: true,
          },
        ],
      });
    if (path.endsWith("/thread/messages") && sent === 2)
      return route.fulfill({
        json: [
          {
            seq: 1,
            speaker: "Assistant",
            body: "## Saved reply\n\n- **Item**\n- `code`",
          },
        ],
      });
    if (path.endsWith("/thread/stream") && ++sent === 2)
      return route.fulfill({
        contentType: "text/event-stream",
        body: 'event:delta\ndata:{"text":"Saved reply"}\n\nevent:done\ndata:{"saved":true}\n\n',
      });
    if (path.endsWith("/thread/stream"))
      return route.fulfill({
        contentType: "text/event-stream",
        body: 'event:error\ndata:{"reason":"TOO_MANY_REQUESTS"}\n\n',
      });
    const json = path.endsWith("/usage/summary")
      ? { limits: { dailyTokens: 1000 } }
      : path.endsWith("/projects")
        ? [
            { id: "a", name: "Alpha" },
            { id: "b", name: "Beta" },
          ]
        : path.includes("/auth/")
          ? { accessToken: "fixture", refreshToken: "fixture" }
          : path.endsWith("/health")
            ? { status: "UP" }
            : [];
    await route.fulfill({ json });
  });
  await page.goto("http://localhost/");
  await page.getByRole("link", { name: "Read the setup guide" }).click();
  const index = page.getByRole("navigation", { name: "Guide index" });
  const reading = page.getByRole("region", { name: "Guide content" });
  await expect(
    reading.getByRole("heading", { name: "Your first session" }),
  ).toBeInViewport();
  await index.getByText("Install Pp for VS Code").click();
  await expect(reading.getByText("Install Pp for VS Code")).toBeInViewport();
  await page.getByRole("link", { name: "Sign in" }).click();
  await page.getByLabel("Email address").fill("test@example.invalid");
  await page.getByLabel("Password").fill("fixture-only-password");
  await page.getByRole("button", { name: "Sign in" }).click();
  const project = page.getByLabel("Project", { exact: true });
  await project.selectOption("b");
  await expect(page.getByText(/3 reviews pending.*2 files/)).toBeVisible();
  await page.getByRole("button", { name: "Clear", exact: true }).click();
  await expect(page.locator(".upload")).toHaveCount(0);
  await page
    .getByTestId("Source")
    .getByRole("button", { name: "Show all" })
    .click();
  await expect(page.locator(".upload")).toHaveText(["caller.js", "sample.js"]);
  await page.getByLabel("Severity").selectOption("HIGH");
  await expect(page.getByText(/No HIGH findings/)).toBeVisible();
  await page.getByRole("button", { name: "Clear filters" }).click();
  await page.getByText("Reviews (1)", { exact: true }).click();
  await page.locator("article:not(.issueCard) summary").first().click();
  await page.getByText("Review evidence").click();
  await page.getByRole("article").getByText("Context Manifest").click();
  await expect(
    page.getByRole("article").getByText("Partial coverage"),
  ).toBeVisible();
  await page.getByRole("button", { name: /Open sample.js/ }).click();
  await expect(page.locator(".findingHighlight")).toBeVisible();
  await expect(
    page.getByRole("button", { name: /Uses util.js/ }),
  ).toBeDisabled();
  await page.getByRole("button", { name: /caller.js L1/ }).click();
  await expect(page.getByTestId("Source").locator("b").first()).toContainText(
    "caller.js",
  );
  await expect(page.locator(".findingHighlight")).toBeVisible();
  await page.getByText("Ask about this finding").click();
  const outgoing = page.waitForRequest((req) =>
    req.url().endsWith("/thread/stream"),
  );
  await page.getByLabel("Question").fill("test");
  await page.getByRole("button", { name: "Send", exact: true }).click();
  const payload = (await outgoing).postDataJSON();
  expect(payload.fileId).toBe("f1");
  for (const part of ["test", "sample.js", "x.run()", "caller.js", "call()"])
    expect(payload.message).toContain(part);
  await expect(page.getByText(/Usage limit reached/)).toBeVisible();
  await expect(page.getByLabel("Question")).toHaveValue("test");
  await page.getByRole("button", { name: "Send", exact: true }).click();
  await expect(page.getByLabel("Question")).toHaveValue("");
  await expect(page.getByText("Saved reply")).toBeVisible();
  const rail = page.locator(".rail");
  const tool = (name: string) =>
    rail.getByRole("button", { name, exact: true }).click();
  const panes = page.locator(".pane");
  await rail.getByTitle("Collapse sidebar").click();
  await expect(rail).toHaveCSS("width", "48px");
  await tool("Chat");
  await page.reload();
  await expect(rail).toHaveCSS("width", "48px");
  await rail.getByTitle("Expand sidebar").click();
  await expect(rail.getByText("Panels", { exact: true })).toBeVisible();
  await expect(panes).toHaveCount(1);
  await expect(page.getByText("Saved reply")).toBeVisible();
  await expect(page.locator(".prose li")).toHaveCount(2);
  await expect(page.locator(".prose code")).toHaveText("code");
  await page.setViewportSize({ width: 680, height: 780 });
  await expect(page.getByLabel("Question")).toBeInViewport();
  await expect(rail.getByTitle("Add Source")).toBeInViewport();
  await page.setViewportSize({ width: 1536, height: 930 });
  await page.getByLabel("Question").fill("Keep this");
  await tool("Add Source");
  await expect(panes).toHaveCount(2);
  const grip = page.locator("[data-separator]").first();
  const pos = (await grip.boundingBox())!;
  await page.mouse.move(pos.x + 2, pos.y + 22);
  await page.mouse.down();
  await page.mouse.move(pos.x + 92, pos.y + 22, { steps: 8 });
  await page.mouse.up();
  const width = (await grip.boundingBox())!.x;
  expect(width).toBeGreaterThan(pos.x + 50);
  await page.reload();
  await expect(panes).toHaveCount(2);
  await expect
    .poll(async () => Math.abs((await grip.boundingBox())!.x - width))
    .toBeLessThan(5);
  await expect(page.getByLabel("Question")).toHaveValue("Keep this");
  await tool("Add Analysis");
  await expect(panes).toHaveCount(3);
  await tool("Add Explorer");
  await expect(panes).toHaveCount(4);
  await tool("Remove Source");
  await expect(panes).toHaveCount(3);
  await tool("Analysis");
  await expect(panes).toHaveCount(1);
  await tool("Graph");
  await expect(page.locator(".fileGraph .react-flow__node")).toHaveCount(2);
  await expect(page.locator(".fileGraph .react-flow__edge")).toHaveCount(1);
  await page
    .locator(".fileGraph .react-flow__node")
    .filter({ hasText: "sample.js" })
    .click();
  await page.getByText("Used by caller.js (2)").click();
  await expect(page.getByText("Uses sample.js (2)")).toBeVisible();
  await page.getByRole("button", { name: "One hop" }).click();
  await page.getByLabel("Find graph file").fill("sample");
  await page.getByLabel("Find graph file").press("Enter");
  await page.getByRole("button", { name: "Open source", exact: true }).click();
  await expect(panes).toHaveCount(2);
  await expect(page.getByTestId("Source").locator("b").first()).toContainText(
    "sample.js",
  );
  await rail.getByTitle("Show all panels").click();
  await expect(panes).toHaveCount(5);
  await tool("Remove Graph");
  await expect(panes).toHaveCount(4);
  const dialog = page.getByRole("dialog");
  await page.getByRole("button", { name: "New project" }).click();
  await expect(dialog).toBeVisible();
  await dialog.getByLabel("Project name").fill("Example");
  await expect(
    dialog.getByRole("button", { name: "Create project" }),
  ).toBeEnabled();
  await page.keyboard.press("Escape");
  await page.getByTitle("Project settings").click();
  await page.locator("aside").getByText("Delete project").click();
  const remove = dialog.getByRole("button", { name: "Delete project" });
  await expect(remove).toBeDisabled();
  await dialog.getByLabel("Confirm project name").fill("Beta");
  await expect(remove).toBeEnabled();
  await dialog.getByText("Cancel").click();

  const filter = page.getByPlaceholder("Filter paths…");
  await filter.fill("counter");
  const question = page.getByLabel("Question");
  await question.fill("Draft question");
  await page.getByRole("link", { name: "Documentation" }).click();
  await index.locator(".chapter").filter({ hasText: "Knowledge Base" }).click();
  await index.getByText("Import documentation from websites").click();
  await expect(
    reading.getByText("Import documentation from websites"),
  ).toBeInViewport();
  for (const button of await index
    .locator('.chapter[aria-expanded="false"]')
    .all()
    .then((list) => list.reverse()))
    await button.click();
  const scroll = (locator: typeof reading) =>
    locator.evaluate((el) => el.scrollTop);
  const y = await scroll(reading);
  await index.evaluate((el) => (el.scrollTop = 120));
  expect(await scroll(index)).toBeGreaterThan(0);
  expect(await scroll(reading)).toEqual(y);
  const offset = await scroll(index);
  await reading.evaluate((el) => (el.scrollTop += 500));
  expect(await scroll(index)).toEqual(offset);
  await page.getByRole("button", { name: "Hide index" }).click();
  await page.reload();
  await expect(index).toBeHidden();
  await page.getByRole("button", { name: "Show index" }).click();
  await page.getByLabel("Search documentation").fill("DOCUMENTATION_HOSTS");
  await expect(index.locator(".topic")).toHaveCount(1);
  await page.getByRole("button", { name: "Clear search" }).click();
  await page.setViewportSize({ width: 680, height: 800 });
  await index.getByText("Pair a folder", { exact: true }).click();
  await expect(index).toBeHidden();
  await expect(
    reading.getByText("Pair a folder", { exact: true }),
  ).toBeInViewport();
  await page.setViewportSize({ width: 1536, height: 930 });
  await page.locator(".toolbar").getByText(/Back/).click();
  await expect(filter).toHaveValue("counter");
  await page.goForward();
  await page.goBack();
  await page.reload();
  await expect(project).toHaveValue("b");
  await expect(question).toHaveValue("Draft question");
  await project.selectOption("a");
  await expect(filter).toHaveValue("");
  await expect(question).toHaveValue("");
  await project.selectOption("b");
  await expect(filter).toHaveValue("counter");
  await page.setViewportSize({ width: 1053, height: 800 });
  await page.getByTitle("Project settings").click();
  const menu = page.locator(".toolbar aside");
  await expect(menu).toBeVisible();
  expect((await menu.boundingBox())!.height).toBeLessThan(125);
  await page.getByTitle("Project settings").click();
  const go = (name: string) =>
    page.getByRole("link", { name, exact: true }).click();
  await go("Connection & Providers");
  const field = (n: string) => page.locator('[name="' + n + '"]');
  await field("workspaceId").fill("workspace-42");
  await page.getByText("Generate token", { exact: true }).click();
  await expect(page.getByLabel("Integration token")).toHaveValue("fixture-one");
  await page.getByText("Generate token", { exact: true }).click();
  await expect(page.getByText("Workspace already registered")).toBeVisible();
  expect(rotations).toBe(0);
  await page.getByText("Replace token", { exact: true }).click();
  await expect(page.getByLabel("Integration token")).toHaveValue("fixture-two");
  expect(rotations).toBe(1);

  const provider = page
    .locator("label")
    .filter({ hasText: "Provider" })
    .locator("select")
    .first();
  await provider.selectOption("LOCAL_OPENAI");
  await field("model").fill("my-model");
  await field("url").fill("http://localhost:4455/v1");
  await field("key").fill("secret-fixture");
  expect(
    await page.evaluate(() => JSON.stringify(sessionStorage)),
  ).not.toContain("secret-fixture");
  await go("Knowledge Base");
  await page.getByText("Website", { exact: true }).click();
  await field("framework").fill("Spring");
  await field("priority").selectOption("HIGH");
  await field("query").fill("transaction");
  await page.reload();
  await expect(field("framework")).toHaveValue("Spring");
  await expect(field("priority")).toHaveValue("HIGH");
  await expect(field("query")).toHaveValue("transaction");
  await go("Connection & Providers");
  await expect(field("workspaceId")).toHaveValue("workspace-42");
  await expect(provider).toHaveValue("LOCAL_OPENAI");
  await expect(field("model")).toHaveValue("my-model");
  await expect(field("url")).toHaveValue("http://localhost:4455/v1");
  await expect(field("key")).toHaveValue("");
  await project.selectOption("a");
  await expect(field("workspaceId")).toHaveValue("");
  await page.getByTitle("Sign out").click();
  await expect(page.getByLabel("Password")).toBeVisible();
  expect(
    await page.evaluate(() =>
      Object.keys(sessionStorage).filter((k) => k.startsWith("pilot.view.")),
    ),
  ).toEqual([]);
});
