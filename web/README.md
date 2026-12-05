# Audio-Go website

Vue 3, TypeScript, Vite, and Tailwind CSS website for the Windows sender,
Android player, project scope, and CI test-build downloads. The mobile React
application is in [`gemacast-mobile/`](../gemacast-mobile/).

## Commands

Run from `web/` with Bun and Node.js `^22.18.0` or `>=24.12.0`.

| Command | Operation |
| --- | --- |
| `bun install --frozen-lockfile` | Install locked dependencies |
| `bun run dev` | Start the Vite development server |
| `bun run type-check` | Check Vue and TypeScript types |
| `bun run build` | Type-check and build into `dist/` |
| `bun run preview` | Serve the production build locally |

The website describes the current product scope: Windows + Android and
Wi-Fi/LAN only. It must not advertise USB, ADB, wired tethering, unsupported
platforms, or microphone streaming as a current feature. Microphone work is
deferred until playback implementation and acceptance are complete.

## Source map

| Path | Content |
| --- | --- |
| `src/App.vue`, `src/views/LandingView.vue` | Page composition |
| `src/components/about/` | Product scope, features and connection flow |
| `src/components/download/` | Windows and Android CI test-build links |
| `src/components/footer/` | FAQ and project links |
| `src/components/header/` | Branding and navigation |
| `src/assets/`, `public/` | GO logo, styles and favicon |
| `src/core/links.ts` | Audio-Go repository, issue and workflow links |

See [README](../README.md), [CONTRIBUTING](../CONTRIBUTING.md), and
[PROJECT_ROADMAP](../docs/PROJECT_ROADMAP.md) for the maintained project scope.
