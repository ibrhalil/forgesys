// E2E server (Playwright webServer): the prod-like jar on its OWN port and a FRESH database, so
// test tenants never land in the dev database and a dev server on :8080 is never reused.
// Needs the stack's PostgreSQL + Mailpit (`docker compose up -d db redis mailpit`); the jar reads
// the stack's DB password and keys from infra/secrets/ (dev profile, K-66).
import { execFileSync, spawn } from 'node:child_process'
import { fileURLToPath } from 'node:url'

const ROOT = fileURLToPath(new URL('../../../', import.meta.url))
const DB = 'forgesys_e2e'
const PORT = process.env.E2E_PORT ?? '8090'

// Recreate the database every run (like CI): no tenants accumulate across runs.
execFileSync('docker', ['compose', 'exec', '-T', 'db', 'sh', '-c',
  `dropdb -U "$POSTGRES_USER" --if-exists --force ${DB} && createdb -U "$POSTGRES_USER" ${DB}`],
  { cwd: ROOT, stdio: 'inherit' })

const server = spawn('java', ['-jar', 'backend/target/forgesys-backend.jar'], {
  cwd: ROOT,
  stdio: 'inherit',
  env: {
    ...process.env,
    SPRING_PROFILES_ACTIVE: 'dev,smtp',
    // dev's mail defaults point at the real mail server (K-62 amend 6): E2E always targets Mailpit,
    // whatever MAIL_* the developer's shell exports.
    MAIL_HOST: 'localhost',
    MAIL_PORT: '1025',
    MAIL_SMTP_AUTH: 'false',
    MAIL_SMTP_SSL: 'false',
    MAIL_SMTP_STARTTLS: 'false',
    MAIL_USERNAME: '',
    MAIL_PASSWORD: '',
    SERVER_PORT: PORT,
    APP_BASE_URL: `http://localhost:${PORT}`,
    SPRING_DATASOURCE_URL: `jdbc:postgresql://localhost:5432/${DB}`,
    LOGGING_FILE_NAME: '', // console only: the output is the Playwright webServer log
  },
})
for (const signal of /** @type {const} */ (['SIGINT', 'SIGTERM'])) {
  process.on(signal, () => server.kill(signal))
}
server.on('exit', (code) => process.exit(code ?? 0))
