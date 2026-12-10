/*
 * Programmer: Michael Soto
 * Date: 2026-12-05
 * Version: 0.7.0
 * Intent: Starts the app with the right API: the real services, or sample data in the
 *         demo build.
 * Decision: The demo build (npm run build:demo, Vite's "demo" mode) loads the sample data
 *           with a dynamic import, so the sample data and its code never ship in the real
 *           build. The fonts are bundled from npm packages rather than loaded from a font
 *           service, so the page works offline and makes no third-party requests.
 */
import './index.css';

import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { createHttpApi } from './api';
import type { TrackerApi } from './api';
import App from './App';

const api: TrackerApi =
  import.meta.env.MODE === 'demo' ? (await import('./demoApi')).createDemoApi() : createHttpApi();

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App api={api} />
  </StrictMode>,
);
