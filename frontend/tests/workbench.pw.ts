import { test, expect } from "@playwright/test";
import { createServer } from "node:http";
import { createRequire } from "node:module";
import { randomUUID } from "node:crypto";
import { once } from "node:events";
import { mkdirSync } from "node:fs";
const port = process.env.PILOT_PORT;
if (!port || !/^\d+$/.test(port) || !process.env.PILOT_CLIENT)
  throw Error("Set PILOT_PORT and PILOT_CLIENT for disposable test");
const origin = "http://localhost:" + port;
const { Client } = createRequire(import.meta.url)(process.env.PILOT_CLIENT);
const mock = createServer(async (req, res) => {
  let raw = "";
  for await (const part of req) raw += part;
  res.setHeader("Content-Type", "application/json");
  if (req.url === "/api/embed")
    return res.end(JSON.stringify({ embeddings: [[1, 2, 3]] }));
  if (req.url !== "/api/chat") {
    res.writeHead(404);
    return res.end();
  }
  const payload = JSON.parse(raw);
  if (payload.stream) {
    res.setHeader("Content-Type", "application/x-ndjson");
    return res.end(
      JSON.stringify({
        message: { content: "The field stores a count." },
        done: true,
      }) + "\n",
    );
  }
  const report = {
    summary: "The class holds a counter.",
    observations: "One variable",
    inferredIntent: "Track a count",
    changes: "Counter field",
    alternatives: "More descriptive name",
    findings: [
      {
        category: "Readability",
        severity: "LOW",
        confidence: 0.9,
        symbol: "x",
        startLine: 2,
        endLine: 2,
        evidence: "int x",
        problem: "Short name",
        consequences: "Ambiguity",
        explanation: "The name does not describe its role",
        solution: "Rename it",
        citations: [],
      },
    ],
  };
  if (!raw.includes("int x")) {
    report.findings = [];
    report.summary = "No observations in this synthetic fixture.";
  }
  res.end(
    JSON.stringify({
      message: {
        content:
          payload.messages.at(-1).content === "Reply with OK"
            ? "OK"
            : JSON.stringify(report),
      },
    }),
  );
});
test.beforeAll(async () => {
  mock.listen(0, "127.0.0.1");
  await once(mock, "listening");
});
test.afterAll(() => {
  mock.closeAllConnections();
  mock.close();
});
test("isolated workbench", async ({ page: p }) => {
  p.setDefaultTimeout(30000);
  const issues: string[] = [];
  p.on("pageerror", (e) => {
    issues.push(e.name);
    console.log(e.name, e.message.slice(0, 100));
  });
  p.on("response", (r) => {
    if (r.status() >= 400)
      console.log(
        r.status(),
        new URL(r.url()).pathname.replace(/[\da-f-]{32,}/g, "id"),
      );
  });
  const by = (name: string) => p.getByRole("button", { name, exact: true }),
    click = (name: string) => by(name).first().click(),
    label = (s: string) => p.getByLabel(s, { exact: true }),
    tab = (s: string) => p.getByRole("link", { name: s, exact: true }).click();
  mkdirSync("../docs/phase11", { recursive: true });
  const shot = async (name: string) => {
    await p.waitForTimeout(600);
    await p.screenshot({
      path: "../docs/phase11/" + name + ".png",
      maskColor: "#85859c",
      mask: [p.locator(".toolbar .push")],
    });
  };
  await p.goto(origin);
  await expect(p.getByText("Backend online")).toBeVisible();
  await shot("sign-in");
  await click("Black mode");
  await shot("black");
  await click("White mode");
  const password = randomUUID(),
    email = randomUUID() + "@example.invalid";
  const credentials = async () => {
    await label("Email address").fill(email);
    await label("Password").fill(password);
  };
  await click("Create account");
  await credentials();
  await p.locator("form .primary").click();
  await click("Sign out");
  await credentials();
  await p.locator("form .primary").click();
  const project = async (name: string) => {
    await click("New project");
    await label("Project name").fill(name);
    await click("Create project");
    await expect(label("Project").locator("option:checked")).toHaveText(name);
  };
  await project("Counter service");
  const projectId = await label("Project").inputValue();
  await p.reload();
  await expect(label("Project")).toHaveValue(projectId);
  await tab("Documentation");
  await expect(p.getByRole("heading",{name:"Install Pp for VS Code"})).toBeVisible();
  await shot("guide");
  await tab("Connection & Providers");
  const endpoint = "http://127.0.0.1:" + (mock.address() as any).port;
  for (const purpose of ["CHAT", "EMBEDDING"]) {
    await p
      .locator("label")
      .filter({ hasText: "Purpose" })
      .locator("select")
      .selectOption(purpose);
    await label("Endpoint").fill(endpoint);
    const model = await label("Model").inputValue();
    expect(model).toBeTruthy();
    await click("Save provider");
    const card = p.locator("article").filter({ hasText: model });
    await card.getByText("Test", { exact: true }).click();
    await expect(
      p.getByText(model + " · Connected", { exact: false }),
    ).toBeVisible();
    await card.getByText("Select", { exact: true }).click();
    await expect(card).toContainText("Selected");
  }
  await shot("providers");
  const workspaceId = randomUUID();
  await label("Workspace ID").fill(workspaceId);
  await click("Generate token");
  const token = await label("Integration token").inputValue();
  await click("Dismiss");
  const client = new Client(
    { endpoint: origin, mode: "pilot", projectId, workspaceId },
    token,
  );
  await client.pair();
  await client.pair(true);
  const send = (
    filePath: string,
    content: string,
    language: string,
    n: number,
  ) =>
    client.send(
      {
        filePath,
        content,
        type: n === 1 ? "CREATED" : "MODIFIED",
        language,
        changedSymbols: [{ symbolId: "<file>", kind: "FILE" }],
        references: [],
        relatedFiles: [],
      },
      n,
    );
  await tab("Workbench");
  const java = "src/main/Counter.java";
  await send(java, "class Counter {\n    int x;\n}", "java", 1);
  await send("web/App.tsx", "export const App=()=>null", "typescriptreact", 1);
  await send("api/main.py", "print(123)", "python", 1);
  const file = (name: string) =>
    p.locator(".branch button").filter({ hasText: name }).first();
  await file("Counter.java").click();
  await expect(p.locator(".monaco-editor").first()).toBeVisible();
  await p.locator("summary").filter({ hasText: /^Reviews \(/ }).click();
  await p.locator("article summary").filter({ hasText: /Counter\.java.*completed/i }).first().click();
  await expect(
    p.getByText("The class holds a counter.", { exact: true }).first(),
  ).toBeVisible();
  await click("Analyze risks");
  await expect(p.getByText("Impact · COMPLETED")).toBeVisible();
  await file("main").click();
  await file("src").click();
  await p.getByRole("button", { name: /^Open src\/main\/Counter\.java.*L2/ }).click();
  await expect(p.getByText(/Selected finding .*Counter\.java.*L2/)).toBeVisible();
  await expect(label("Source revision")).toHaveValue("1");
  await click("Add Explorer");
  await click("Expand all");
  await click("Add Chat");
  await expect(file("Counter.java")).toBeVisible();
  await label("Source revision").selectOption("0");
  await label("Question").fill("Explain the field");
  await click("Send");
  await expect(
    p.getByText("The field stores a count.", { exact: true }),
  ).toBeVisible();
  await shot("workbench");
  await click("Black mode");
  await shot("workbench-black");
  const separator = p.getByRole("separator").first();
  const before = await separator.boundingBox();
  await separator.press("ArrowRight");
  await expect
    .poll(async () => (await separator.boundingBox())?.x)
    .not.toBe(before?.x);
  await click("Remove Explorer");
  await expect(file("Counter.java")).toBeHidden();
  await click("Add Explorer");
  await click("White mode");
  await send(java, "class Counter {\n    int x = 1;\n}", "java", 2);
  await expect(p.getByText(java + " · r2", { exact: true })).toBeVisible();
  await label("Compare with").selectOption("1");
  await expect(p.getByText("Risk changes")).toBeVisible();
  await shot("comparison");
  await tab("Knowledge Base");
  async function upload(name: string) {
    await p.locator("input[type=file]").setInputFiles({
      name,
      mimeType: "text/plain",
      buffer: Buffer.from("Use descriptive names for counters. " + name),
    });
    await click("Upload document");
    await expect(
      p.locator("article").filter({ hasText: name }).first(),
    ).toContainText("COMPLETED");
  }
  await upload("Guide.md");
  await upload("Reference.txt");
  const priority = label("Priority Reference.txt");
  await priority.selectOption("HIGH");
  await expect(priority).toHaveValue("HIGH");
  await p.locator("textarea[name=query]").fill("counter");
  await click("Preview retrieval");
  await expect(p.getByText("1 · Reference.txt")).toBeVisible();
  await shot("knowledge");
  await priority.selectOption("DISABLED");
  await expect(priority).toHaveValue("DISABLED");
  await click("Preview retrieval");
  await expect(p.getByText("1 · Guide.md")).toBeVisible();
  await expect(p.getByText(/^\d · Reference.txt/)).toHaveCount(0);
  p.once("dialog", (d) => d.accept());
  await click("Delete document");
  await expect(by("Delete document")).toHaveCount(1);
  const pdfPage = await p.context().newPage();
  await pdfPage.setContent(
    "<p>Counter increments must preserve the existing total.</p>",
  );
  const buffer = await pdfPage.pdf();
  await pdfPage.close();
  await p.locator("input[type=file]").setInputFiles({
    name: "Counter.pdf",
    mimeType: "application/pdf",
    buffer,
  });
  await click("Upload document");
  await expect(
    p.locator("article").filter({ hasText: "Counter.pdf" }).first(),
  ).toContainText("COMPLETED", { timeout: 45000 });
  await project("Empty workspace");
  await expect(p.getByText("No knowledge sources yet.")).toBeVisible();
  await tab("Workbench");
  await expect(file("Counter.java")).toHaveCount(0);
  await label("Project").selectOption(projectId);
  await expect(file("Counter.java")).toBeVisible();
  await tab("Connection & Providers");
  await p.getByText("Cost & usage").click();
  await click("Edit");
  await label("Timeout (s)").fill("35");
  await click("Save provider");
  await expect(by("Cancel edit")).toHaveCount(0);
  p.once("dialog", (d) => d.accept());
  await click("Revoke");
  await expect(by("Revoke")).toHaveCount(0);
  await p.getByText("Retention & erasure").click();
  p.once("dialog", (d) => d.accept("ERASE " + projectId));
  const erased = p.waitForResponse((r) => r.url().endsWith("/retention/purge"));
  await click("Erase project content");
  expect((await erased).ok()).toBeTruthy();
  expect(issues).toEqual([]);
});
