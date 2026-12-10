import { expect, test } from '@playwright/test'

test('home and login pages render cleanly', async ({ page }) => {
  await page.goto('/')
  await expect(page.getByText('航空订票')).toBeVisible()

  await page.goto('/login')
  await expect(page.getByRole('button', { name: /登录/ })).toBeVisible()
})
