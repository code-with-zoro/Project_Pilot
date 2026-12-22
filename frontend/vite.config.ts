import { defineConfig } from "vite";
import tailwind from "@tailwindcss/vite";
export default defineConfig({
  plugins: [tailwind()],
  server: {
    host: "127.0.0.1",
    proxy: process.env.PILOT_BACKEND
      ? {
          "/api/": process.env.PILOT_BACKEND,
          "/actuator/": process.env.PILOT_BACKEND,
        }
      : undefined,
  },
});
