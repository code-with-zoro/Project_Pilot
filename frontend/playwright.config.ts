import { defineConfig } from "@playwright/test";
export default defineConfig({
  testDir: "./tests",
  testMatch: "**/*.pw.ts",
  workers: 1,
  timeout: 240000,
  expect: { timeout: 25000 },
  use: {
    browserName: "chromium",
    channel: process.env.PILOT_BROWSER || "msedge",
    viewport: { width: 1536, height: 930 },
    trace: "off",
    video: "off",
  },
});
