import { expect, test } from '@playwright/test'
import { mkdir } from 'node:fs/promises'
import { resolve } from 'node:path'

test('registers a laboratory and captures every module at desktop resolutions', async ({ page }) => {
  test.setTimeout(300_000)
  const screenshotDirectory = resolve(process.cwd(), '..', 'docs', 'screenshots')
  await mkdir(screenshotDirectory, { recursive: true })
  await page.addInitScript(() => {
    if (!localStorage.getItem('labcare_token')) {
      localStorage.setItem('labcare_token', 'expired-or-invalid-token')
    }
  })
  await page.goto('/login')
  await expect(page.getByText('Welcome back')).toBeVisible()
  await page.screenshot({ path: resolve(screenshotDirectory, 'login-1366x768.png'), fullPage: false })
  await page.setViewportSize({ width: 1920, height: 1080 })
  await page.screenshot({ path: resolve(screenshotDirectory, 'login-1920x1080.png'), fullPage: false })
  await page.setViewportSize({ width: 1366, height: 768 })
  await page.getByRole('button', { name: 'Forgot password' }).click()
  await expect(page.getByText('Reset password')).toBeVisible()
  await page.getByLabel('Account email').fill('unknown-demo@example.com')
  await page.getByRole('button', { name: 'Send reset request' }).click()
  await expect(page.getByText(/If the account exists/i)).toBeVisible()
  await page.getByRole('button', { name: 'Back to sign in' }).click()
  await page.getByRole('button', { name: 'Register laboratory' }).click()

  await page.getByLabel('Laboratory name').fill(`Fictional QA Lab ${Date.now()}`)
  await page.getByLabel('Branch name').fill('Main Branch')
  await page.getByLabel('Owner name').fill('Fictional Owner')
  await page.getByLabel('Email').fill(`e2e-${Date.now()}@example.com`)
  await page.getByLabel('Password').fill('StrongPassword123!')
  await page.getByRole('button', { name: 'Create laboratory' }).click()

  await expect(page).toHaveURL(/\/dashboard/)
  await expect(page.getByText('Laboratory operations overview')).toBeVisible()
  await expect(page.getByText('Patient registrations')).toBeVisible()

  const routes = [
    'dashboard',
    'patients',
    'doctors',
    'appointments',
    'orders',
    'tests',
    'samples',
    'sample-tracking',
    'results',
    'reports',
    'laboratory-reports',
    'billing',
    'payments',
    'outstanding',
    'financial-reports',
    'inventory',
    'suppliers',
    'purchases',
    'stock-alerts',
    'administration',
    'roles',
    'laboratory-profile',
    'report-designer',
    'invoice-template',
    'whatsapp-settings',
    'email-settings',
    'delivery-history',
    'audit',
    'settings',
    'backup',
    'notifications',
    'subscription',
  ]

  for (const viewport of [
    { width: 1366, height: 768 },
    { width: 1920, height: 1080 },
  ]) {
    await page.setViewportSize(viewport)
    for (const route of routes) {
      await page.goto(`/${route}`)
      await page.waitForTimeout(3000)
      await expect(page.locator('main')).toBeVisible()
      await page.screenshot({
        path: resolve(screenshotDirectory, `ui-${route}-${viewport.width}x${viewport.height}.png`),
        fullPage: false,
      })
    }
  }
})
