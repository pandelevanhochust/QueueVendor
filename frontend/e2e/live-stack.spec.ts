import { test, expect } from '@playwright/test';

const LIVE_ENABLED = process.env.E2E_LIVE_STACK === '1';

test.describe('Live-Stack E2E Smoke (Real Spring Boot + Next.js, ZERO API mocks)', () => {
  test.skip(!LIVE_ENABLED, 'Set E2E_LIVE_STACK=1 to run against live Spring Boot + Next.js');

  test('Sign-Up -> Quick Setup -> Create Booking -> Live Guest QR -> Start/Finish -> Rating -> Guests & Daily Reports -> Delete Studio', async ({
    page,
    browser,
    request,
  }, testInfo) => {
    test.skip(testInfo.project.name !== 'desktop', 'Run live-stack smoke on desktop project');

    const uid = `${Date.now()}-${Math.floor(Math.random() * 10_000)}`;
    const studioName = `Live Studio ${uid}`;
    const email = `owner-${uid}@favori.vn`;

    // 0. Verify legacy /api/state returns 404 on live backend
    const legacyRes = await request.get('/api/state');
    expect(legacyRes.status()).toBe(404);

    // 1. Sign up a brand-new Studio via /signup
    await page.goto('/signup');
    await page.getByRole('button', { name: /EN — English/ }).click();
    await expect(page.getByRole('heading', { name: 'Create your Studio' })).toBeVisible();

    await page.getByLabel('Studio name').fill(studioName);
    await page.getByLabel('Owner Admin name').fill('Minh Live');
    await page.getByLabel('Email').fill(email);
    await page.getByLabel(/Password/).fill('password123');
    await page.getByRole('button', { name: 'Create Studio' }).click();

    // 2. Complete 3-step Studio Quick Setup (Hours -> Room -> Finish)
    await expect(page.getByRole('heading', { name: 'Studio Quick Setup' })).toBeVisible({
      timeout: 15_000,
    });
    await page.getByRole('button', { name: 'Save & continue' }).click();

    await page.getByLabel('Room name').fill('Garden Live');
    await page.getByLabel('Backdrop / theme').fill('Botanical Green');
    await page.getByRole('button', { name: 'Add Room' }).click();
    await expect(page.getByText('Garden Live', { exact: true })).toBeVisible();
    await page.getByRole('button', { name: 'Continue to Team' }).click();
    await page.getByRole('button', { name: 'Finish setup' }).click();

    // 3. Queue Board -> Create Booking & Open reusable QR Link
    await expect(page.getByRole('heading', { name: 'Queue Board' })).toBeVisible();
    await page.getByRole('button', { name: 'New Booking' }).click();
    await page.locator('#booking-guest-name').fill('Lan Live');
    await page.locator('#booking-staff-note').fill('Live E2E visit');
    await page.getByRole('button', { name: 'Create & Open QR' }).click();

    await expect(page.getByTestId('booking-qr-modal')).toBeVisible({ timeout: 10_000 });
    const rawQrUrl =
      (await page.getByTestId('booking-qr-preview-link').getAttribute('href'))?.trim() ?? '';
    expect(rawQrUrl).toContain('/guest?token=');
    const tokenMatch = rawQrUrl.match(/token=([A-Za-z0-9_-]+)/);
    expect(tokenMatch?.[1]).toBeTruthy();
    const guestPath = `/guest?token=${tokenMatch![1]}`;

    // Close QR modal on staff page
    await page.getByRole('button', { name: 'Close' }).first().click();
    await expect(page.getByTestId('booking-qr-modal')).toHaveCount(0);

    // 4. Open public /guest?token=... in a fresh unauthenticated Guest browser context
    const guestContext = await browser.newContext({ viewport: { width: 390, height: 844 } });
    const guestPage = await guestContext.newPage();
    try {
      await guestPage.goto(guestPath);
      await guestPage.getByRole('button', { name: /EN — English/ }).click();
      await expect(guestPage.getByRole('heading', { name: studioName })).toBeVisible({
        timeout: 10_000,
      });
      await expect(guestPage.getByTestId('guest-ticket-number')).toContainText('#1');
      await expect(guestPage.getByTestId('guest-hero-card')).toContainText('Lan Live');
      await expect(guestPage.getByTestId('guest-status-badge')).toBeVisible();

      // 5. Staff starts and finishes the Session on the live Queue Board
      const sessionBtn = page.locator('button[data-testid^="timeline-session-"]').first();
      await expect(sessionBtn).toBeVisible();
      await sessionBtn.click();

      await page.getByRole('button', { name: 'Invite in' }).click();
      await expect(page.getByTestId('session-detail-status-banner')).toContainText('On air');

      await page.getByRole('button', { name: 'Finish Session' }).click();
      await page.getByRole('button', { name: 'Confirm Finish' }).click();
      await expect(page.getByTestId('session-detail-status-banner')).toContainText('Done');
      await page.getByRole('button', { name: 'Close' }).first().click();

      // 6. Guest refreshes live page -> sees Finished rating card -> submits Happy rating & feedback
      await guestPage.reload();
      await expect(guestPage.getByTestId('guest-rating-card')).toBeVisible({ timeout: 10_000 });
      await guestPage.getByTestId('guest-rating-happy').click();
      await expect(guestPage.getByTestId('guest-rating-saved')).toBeVisible({ timeout: 10_000 });
      await guestPage.locator('#guest-feedback-input').fill('Wonderful live studio experience!');
      await guestPage.getByTestId('guest-feedback-submit').click();
      await expect(guestPage.getByTestId('guest-feedback-status')).toBeVisible({ timeout: 10_000 });
    } finally {
      await guestContext.close();
    }

    // 7. Verify rating & feedback appear in Guests & Feedback directory
    const visibleNav = page.locator('nav:visible');
    await visibleNav.getByRole('link', { name: 'Guests & Feedback' }).click();
    await expect(page.getByTestId('guests-directory-table')).toContainText('Lan Live');
    await expect(page.getByTestId('guests-directory-table')).toContainText(
      'Wonderful live studio experience!',
    );

    // 8. Verify Daily Reports reflect 1 Booking, 1/1 Done Session, and 1 Happy rating
    await visibleNav.getByRole('link', { name: 'Studio Admin' }).click();
    await page.getByRole('tab', { name: 'Daily Reports' }).click();
    await expect(page.getByTestId('kpi-bookings-total')).toHaveText('1', { timeout: 10_000 });
    await expect(page.getByTestId('kpi-sessions-done')).toHaveText('1 / 1');
    await expect(page.getByTestId('reports-ratings-grid')).toContainText('1');

    // 9. Owner Admin Danger Zone deletes the test Studio cleanly (live DELETE /api/studio with Room/Booking/Session/QR!)
    await page.getByRole('tab', { name: 'Rooms & Hours' }).click();
    await expect(page.getByTestId('studio-danger-zone')).toBeVisible();
    await page.getByTestId('delete-studio-open-btn').click();
    await page.getByTestId('delete-studio-confirm-input').fill(studioName);
    await page.getByRole('button', { name: 'Delete Studio permanently' }).click();
    await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible({ timeout: 10_000 });
  });
});
