import { defineConfig } from '@playwright/test'

export default defineConfig({
  testDir: './tests',
  testMatch: '**/*.spec.ts',
  timeout: 30000,
  use: {
    baseURL: process.env.ATS_E2E_URL || 'http://127.0.0.1:5173',
    headless: true
  }
})
