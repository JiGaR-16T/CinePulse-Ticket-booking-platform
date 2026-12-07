# Prompt #17 — Frontend Workspace Inspection

- **Host OS & Shell:** `Windows_NT` (Windows PowerShell 5.1)
- **Node.js / npm:** Node `v26.7.0`, npm `11.19.0`
- **Existing Frontend Packages (`frontend/package.json`):**
  - Runtime: `react@^19.3.1`, `react-dom@^19.3.1`, `react-router-dom@^7.18.7`, `axios@^1.22.0`, `qrcode.react@^4.2.0`
  - Styling & Build: `tailwindcss@^4.3.5`, `@tailwindcss/vite@^4.3.5`, `vite` (`@vitejs/plugin-react@^6.3.1`), `typescript@~6.0.3` (strict mode enabled in `tsconfig.app.json`)
  - Testing & Linting: `vitest@^5.1.2`, `@testing-library/react@^16.3.3`, `@testing-library/jest-dom@^8.0.0`, `jsdom@^31.0.1`, `eslint@^10.16.0`, `typescript-eslint@^8.74.0`, `eslint-plugin-react-hooks@^7.1.1`, `eslint-plugin-react-refresh@^0.5.8`
- **Tailwind v4 Setup:** `@tailwindcss/vite` plugin registered in `vite.config.ts`; `src/styles/index.css` contains only `@import "tailwindcss";` (no `@theme` tokens yet).
- **Existing Files & Placeholders:**
  - `index.html`, `eslint.config.js`, `vite.config.ts` (missing `/api` proxy), `.env.example` (`VITE_API_BASE_URL=http://localhost:8080/api/v1`)
  - `src/main.tsx` mounts `<App />`
  - `src/app/App.tsx` contains a single inline `<HomePlaceholder />` rendering `"CinePulse"` on `/`
  - `src/test/App.test.tsx` tests only that `/` renders `"CinePulse"`
  - Empty folder skeleton with `.gitkeep`: `api/`, `components/ui/`, `features/`, `hooks/`, `layouts/`, `lib/`, `pages/admin/`, `pages/customer/`, `routes/`, `types/`
- **Backend Precheck Baseline (Verified Immediately Prior):**
  - Backend: `79` Surefire + `199` Failsafe = `278/278` tests green
  - Frontend: `eslint .`, `vitest --run` (`1/1`), `tsc -b && vite build` clean
- **Open Questions Carried Forward (`docs/progress/decisions.md`):**
  - Production SMTP/email dispatch for password reset remains deferred to environment/deployment config (`devResetToken` returned only on `dev` profile).
