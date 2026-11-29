import { defineConfig, devices } from '@playwright/test'

// K-57: E2E against the prod-like single-jar topology (backend + embedded frontend). Prereqs:
// `docker compose up -d db redis mailpit` and a FULL reactor build `./mvnw clean package
// -DskipTests` (the -pl backend -am shortcut skips the frontend module = no SPA in the jar).
// The jar runs on its own port with a fresh `forgesys_e2e` database (e2e/support/start-server.mjs)
// — the machine's main database and a dev server on :8080 are never touched.
// APP_E2E_URL set = test an already running stack instead; it must deliver mail to a Mailpit
// (MAILPIT_URL) — local prod mode sends real mail and is not an E2E target.
const EXTERNAL_URL = process.env.APP_E2E_URL
const E2E_URL = EXTERNAL_URL ?? 'http://localhost:8090'

export default defineConfig({
  testDir: './e2e',
  timeout: 30_000,
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 1 : 0,
  workers: process.env.CI ? 2 : undefined,
  reporter: [['html', { open: 'never' }]],
  use: {
    baseURL: E2E_URL,
    trace: 'on-first-retry',
    // An external stack behind Traefik may serve a self-signed certificate.
    ignoreHTTPSErrors: !!EXTERNAL_URL,
  },
  projects: [
    {
      name: 'chromium',
      use: { ...devices['Desktop Chrome'] },
    },
  ],
  webServer: EXTERNAL_URL ? undefined : {
    command: 'node e2e/support/start-server.mjs',
    // Health is DOWN until the startup tenant passes finish (readiness) — tests start after.
    url: `${E2E_URL}/actuator/health`,
    timeout: 120_000,
    reuseExistingServer: false,
  },
})
