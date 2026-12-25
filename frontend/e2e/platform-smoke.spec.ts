import { test, expect } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';

test.describe('Platform foundation smoke & WCAG 2.1 AA checks', () => {
  test.beforeEach(async ({ page }) => {
    await page.route('**/api/staff/status', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ authenticated: false, name: null }),
      }),
    );
    await page.route('**/api/manager/status', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ configured: true, authenticated: false }),
      }),
    );
  });

  test('defaults to Vietnamese, switches to English with localStorage persistence, and enforces typography & touch targets', async ({
    page,
  }) => {
    await page.goto('/');

    const viBtn = page.getByRole('button', { name: /VI — Tiếng Việt/ });
    const enBtn = page.getByRole('button', { name: /EN — English/ });

    await expect(viBtn).toBeVisible();
    await expect(viBtn).toHaveAttribute('aria-pressed', 'true');
    await expect(enBtn).toHaveAttribute('aria-pressed', 'false');
    await expect(page.locator('html')).toHaveAttribute('lang', 'vi');

    // Typography & minimum body size >= 14px
    const bodyStyle = await page.evaluate(() => {
      const style = window.getComputedStyle(document.body);
      return {
        fontFamily: style.fontFamily,
        fontSize: parseFloat(style.fontSize),
      };
    });
    expect(bodyStyle.fontFamily.toLowerCase()).toContain('be vietnam pro');
    expect(bodyStyle.fontSize).toBeGreaterThanOrEqual(14);

    // Touch targets >= 44x44px
    const viBox = await viBtn.boundingBox();
    const enBox = await enBtn.boundingBox();
    expect(viBox?.width ?? 0).toBeGreaterThanOrEqual(44);
    expect(viBox?.height ?? 0).toBeGreaterThanOrEqual(44);
    expect(enBox?.width ?? 0).toBeGreaterThanOrEqual(44);
    expect(enBox?.height ?? 0).toBeGreaterThanOrEqual(44);

    // Switch to English and verify persistence across reload
    await enBtn.click();
    await expect(enBtn).toHaveAttribute('aria-pressed', 'true');
    await expect(page.locator('html')).toHaveAttribute('lang', 'en');
    await expect(page.getByRole('button', { name: 'Sign in', exact: true })).toBeVisible();
    expect(await page.evaluate(() => window.localStorage.getItem('favori_lang'))).toBe('en');

    await page.reload();
    await expect(page.locator('html')).toHaveAttribute('lang', 'en');
    await expect(enBtn).toHaveAttribute('aria-pressed', 'true');
    await expect(page.getByRole('button', { name: 'Sign in', exact: true })).toBeVisible();

    // Switch back to Vietnamese
    await viBtn.click();
    await expect(page.locator('html')).toHaveAttribute('lang', 'vi');
    await expect(page.getByRole('button', { name: 'Đăng nhập', exact: true })).toBeVisible();
  });

  test('translates structured backend error codes cleanly into VI and EN', async ({ page }) => {
    await page.route('**/api/staff/login', (route) =>
      route.fulfill({
        status: 401,
        contentType: 'application/json',
        body: JSON.stringify({
          code: 'INVALID_CREDENTIALS',
          params: {},
          message: 'RAW_UNTRANSLATED_FALLBACK',
        }),
      }),
    );

    await page.goto('/');
    await page.getByLabel('Tên nhân viên').fill('Mia');
    await page.getByLabel('Mật khẩu').fill('wrongpass');
    await page.getByRole('button', { name: 'Đăng nhập', exact: true }).click();

    const inlineAlert = page.locator('.inline-alert[role="alert"]');
    await expect(inlineAlert).toContainText('Tên đăng nhập hoặc mật khẩu không đúng');
    await expect(inlineAlert).not.toContainText('RAW_UNTRANSLATED_FALLBACK');

    await page.getByRole('button', { name: /EN — English/ }).click();
    await page.getByRole('button', { name: 'Sign in', exact: true }).click();

    await expect(inlineAlert).toContainText('Incorrect username or password');
    await expect(inlineAlert).not.toContainText('RAW_UNTRANSLATED_FALLBACK');
  });

  test('passes WCAG 2.1 AA axe-core checks on login and guest screens', async ({ page }) => {
    await page.goto('/');
    await expect(page.getByRole('button', { name: 'Đăng nhập', exact: true })).toBeVisible();

    const loginAxe = await new AxeBuilder({ page })
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
      .analyze();
    const loginSerious = loginAxe.violations.filter(
      (v) => v.impact === 'critical' || v.impact === 'serious',
    );
    expect(loginSerious, JSON.stringify(loginSerious, null, 2)).toEqual([]);

    await page.route('**/api/guest/missing-token', (route) =>
      route.fulfill({
        status: 404,
        contentType: 'application/json',
        body: JSON.stringify({
          code: 'QR_LINK_NOT_FOUND',
          params: {},
          message: 'Không tìm thấy lượt khách này',
        }),
      }),
    );

    await page.goto('/guest?token=missing-token');
    await expect(page.locator('.inline-alert[role="alert"]')).toBeVisible();

    const guestAxe = await new AxeBuilder({ page })
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
      .analyze();
    const guestSerious = guestAxe.violations.filter(
      (v) => v.impact === 'critical' || v.impact === 'serious',
    );
    expect(guestSerious, JSON.stringify(guestSerious, null, 2)).toEqual([]);
  });
});
