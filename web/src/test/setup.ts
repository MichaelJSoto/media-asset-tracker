/*
 * Programmer: Michael Soto
 * Date: 2026-12-05
 * Version: 0.7.0
 * Intent: Runs before every test file.
 * Decision: Adds jest-dom's readable matchers, such as toBeInTheDocument, and unmounts
 *           whatever a test rendered so the next test starts from an empty page.
 */
import '@testing-library/jest-dom/vitest';
import { cleanup } from '@testing-library/react';
import { afterEach } from 'vitest';

afterEach(() => {
  cleanup();
});
