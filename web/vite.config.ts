/*
 * Programmer: Michael Soto
 * Date: 2026-12-05
 * Version: 0.7.0
 * Intent: Build, dev server and test settings for the web page.
 * Decision: The dev server proxies /api to asset-api (8080) and /distribution to
 *           distribution-service (8081), the same paths nginx uses in the container, so the
 *           page always calls its own origin and neither service needs CORS settings.
 *           Vitest reads this same file and runs the tests in jsdom, a browser stand-in, so
 *           the components are tested without a real browser.
 */
/// <reference types="vitest/config" />
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

export default defineConfig({
  plugins: [react()],
  server: {
    port: 3000,
    proxy: {
      '/api': 'http://localhost:8080',
      '/distribution': {
        target: 'http://localhost:8081',
        rewrite: (path) => path.replace(/^\/distribution/, ''),
      },
    },
  },
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    restoreMocks: true,
  },
});
