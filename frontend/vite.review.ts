import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";

enum ReviewMode {
  Offline = "offline",
  Live = "live",
}

const designPort = 3002;
const livePort = 3003;
const gateway = "http://localhost:8080";
const prefix = "/__review_api";

export default defineConfig(({ mode, command }) => {
  if (command !== "serve" || (mode !== ReviewMode.Live && mode !== ReviewMode.Offline)) {
    throw new Error("Use dev:design or dev:live");
  }
  const offline = mode === ReviewMode.Offline;
  const port = offline ? designPort : livePort;
  const origin = `http://localhost:${port}`;
  return {
    plugins: [react()],
    define: {
      "import.meta.env.VITE_REVIEW_OFFLINE": JSON.stringify(offline),
      "import.meta.env.VITE_REVIEW_API": JSON.stringify(prefix),
    },
    server: {
      host: "localhost",
      strictPort: true,
      port,
      cors: false,
      headers: offline
        ? { "Content-Security-Policy": `connect-src 'self' ws://localhost:${port}` }
        : {},
      proxy: offline
        ? undefined
        : {
            [prefix]: {
              target: gateway,
              changeOrigin: true,
              rewrite: (path) => path.slice(prefix.length),
              bypass(request) {
                if (request.headers.origin && request.headers.origin !== origin) return false;
                if (request.headers.origin === origin) request.headers.origin = gateway;
              },
            },
          },
    },
  };
});
