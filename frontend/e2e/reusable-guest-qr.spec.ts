import { test, expect } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';

async function assertNoSeriousAxeViolations(page: import('@playwright/test').Page) {
  const results = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
    .analyze();
  const serious = results.violations.filter(
    (v) => v.impact === 'critical' || v.impact === 'serious',
  );
  expect(serious, JSON.stringify(serious, null, 2)).toEqual([]);
}

test.describe('Ticket 06: Reusable Booking QR Link & Mobile-First Live Guest Queue', () => {
  test('Desktop (1280x800): Staff opens reusable BookingQrModal from SessionDetailModal with Copy Link, Preview Guest View, no duplicate minting, and WCAG 2.1 AA', async ({
    page,
  }) => {
    await page.setViewportSize({ width: 1280, height: 800 });

    const token = 'ReuseToken1234567890abcd';
    let qrCalls = 0;

    await page.route('**/api/auth/me', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          authenticated: true,
          account: {
            id: 9,
            studioId: 50,
            loginId: 'mia.staff',
            displayName: 'Mia Staff',
            role: 'STAFF',
            active: true,
          },
          studio: {
            id: 50,
            name: 'Sunny Garden Studio',
            defaultOpenTime: '09:00',
            defaultCloseTime: '21:00',
          },
        }),
      }),
    );

    await page.route('**/api/studio/settings', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          id: 50,
          name: 'Sunny Garden Studio',
          defaultOpenTime: '09:00',
          defaultCloseTime: '21:00',
          cleaningIntervalMinutes: 120,
          cleaningChecklist: ['Wipe mirrors'],
        }),
      }),
    );

    await page.route('**/api/rooms**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          rooms: [
            {
              id: 1,
              studioId: 50,
              name: 'Garden Room',
              description: 'Natural light',
              backdropTheme: 'Botanical',
              defaultDurationMinutes: 10,
              active: true,
              displayOrder: 0,
            },
          ],
        }),
      }),
    );

    await page.route('**/api/operating-days/today', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          id: 500,
          studioId: 50,
          dayDate: '2026-12-25',
          openTime: '09:00',
          closeTime: '21:00',
          nextTicketNumber: 2,
          revision: 1,
          serverNow: '2026-12-25T03:00:00Z',
          timezone: 'Asia/Ho_Chi_Minh',
        }),
      }),
    );

    await page.route('**/api/cleaning/status', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          operatingDayId: 500,
          dayDate: '2026-12-25',
          timezone: 'Asia/Ho_Chi_Minh',
          serverNow: '2026-12-25T03:00:00Z',
          revision: 1,
          openTime: '09:00',
          closeTime: '21:00',
          withinOperatingHours: true,
          intervalMinutes: 120,
          checklist: ['Wipe mirrors'],
          status: 'UPCOMING',
          isDue: false,
          nextDueAt: '2026-12-25T05:00:00Z',
          nextDueTime: '12:00',
          snoozedUntil: null,
          snoozedUntilTime: null,
          activeTask: null,
          history: [],
        }),
      }),
    );

    await page.route('**/api/board**', (route) => {
      const url = route.request().url();
      if (url.includes('/api/board/bookings/101/qr')) {
        qrCalls++;
        return route.fulfill({
          status: qrCalls === 1 ? 201 : 200,
          contentType: 'application/json',
          body: JSON.stringify({
            token,
            url: `http://localhost:3106/guest?token=${token}`,
            bookingId: 101,
            ticketNumber: 1,
            guestName: 'Lan',
            expiresAt: '2026-12-25T06:20:00Z',
            created: qrCalls === 1,
          }),
        });
      }
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          unchanged: false,
          operatingDay: {
            id: 500,
            studioId: 50,
            dayDate: '2026-12-25',
            openTime: '09:00',
            closeTime: '21:00',
            nextTicketNumber: 2,
            revision: 1,
            serverNow: '2026-12-25T03:00:00Z',
            timezone: 'Asia/Ho_Chi_Minh',
          },
          rooms: [
            {
              id: 1,
              studioId: 50,
              name: 'Garden Room',
              description: 'Natural light',
              backdropTheme: 'Botanical',
              defaultDurationMinutes: 10,
              active: true,
              displayOrder: 0,
            },
          ],
          bookings: [
            {
              id: 101,
              studioId: 50,
              operatingDayId: 500,
              ticketNumber: 1,
              guestName: 'Lan',
              staffNote: 'Birthday',
              createdById: 9,
              createdAt: '2026-12-25T02:50:00Z',
              sessionIds: [201],
              overrunWarning: false,
            },
          ],
          sessions: [
            {
              id: 201,
              studioId: 50,
              operatingDayId: 500,
              bookingId: 101,
              ticketNumber: 1,
              guestName: 'Lan',
              roomId: 1,
              roomName: 'Garden Room',
              sequenceOrder: 1,
              scheduledStart: '10:00',
              scheduledEnd: '10:10',
              durationMinutes: 10,
              status: 'WAITING',
              startedAt: null,
              finishedAt: null,
              overrideUsed: false,
              overrunWarning: false,
              createdAt: '2026-12-25T02:50:00Z',
            },
          ],
          nextGuestReminders: [],
          overrunBookingIds: [],
          overrunSessionIds: [],
          revision: 1,
          serverNow: '2026-12-25T03:00:00Z',
        }),
      });
    });

    await page.goto('/');

    // Click the booked Session on the timeline to open SessionDetailModal
    const sessionBtn = page.getByRole('button', { name: /#1 Lan/i }).first();
    await expect(sessionBtn).toBeVisible();
    await sessionBtn.click();

    // Open BookingQrModal (first creation)
    const openQrBtn = page.getByTestId('open-booking-qr-btn');
    await expect(openQrBtn).toBeVisible();
    await openQrBtn.click();

    await expect(page.getByTestId('booking-qr-modal')).toBeVisible();
    await expect(page.getByTestId('booking-qr-url')).toContainText(`/guest?token=${token}`);
    await expect(page.getByTestId('booking-qr-expiry')).toContainText('13:20 GMT+7');

    // Preview Guest View link points to /guest?token=<token>
    const previewLink = page.getByTestId('booking-qr-preview-link');
    await expect(previewLink).toHaveAttribute('href', new RegExp(`/guest\\?token=${token}$`));

    // Copy Link button works and shows visual feedback
    await page.getByTestId('booking-qr-copy-btn').click();
    await expect(page.getByTestId('booking-qr-copy-btn')).toContainText(/Đã sao chép|Copied/);

    // WCAG 2.1 AA check on BookingQrModal
    await assertNoSeriousAxeViolations(page);

    // Close and reopen QR modal -> reuses exact same token without duplicate creation
    await page.getByTestId('booking-qr-modal').getByRole('button', { name: 'Đóng', exact: true }).click();
    await sessionBtn.click();
    await page.getByTestId('open-booking-qr-btn').click();

    await expect(page.getByTestId('booking-qr-url')).toContainText(`/guest?token=${token}`);
    await expect(page.getByTestId('booking-qr-reused')).toBeVisible();
    expect(qrCalls).toBe(2);
  });

  test('Mobile (375x812): Live queue status, itinerary, survey, ON_AIR countdown, REMIND consistency, offline Retry banner, rating + clearable feedback, VI|EN toggle, and WCAG 2.1 AA', async ({
    page,
  }) => {
    await page.setViewportSize({ width: 375, height: 812 });

    const token = 'LiveMobileToken123456789';
    let phase: 'waiting' | 'on_air' | 'remind' | 'done' = 'waiting';
    let forceOffline = false;
    let survey = {
      name: null as string | null,
      firstVisit: null as boolean | null,
      source: null as string | null,
      social: null as string | null,
      submitted: false,
    };
    let rating: 'sad' | 'neutral' | 'happy' | null = null;
    let feedback = '';
    let feedbackSubmitted = false;
    const feedbackSubmissions: string[] = [];

    const buildPayload = () => {
      const nowIso = new Date().toISOString();
      const startedFiveMinAgo = new Date(Date.now() - 5 * 60_000).toISOString();
      const finishedTwoMinAgo = new Date(Date.now() - 2 * 60_000).toISOString();

      if (phase === 'waiting') {
        return {
          token,
          studioName: 'Sunny Garden Studio',
          dayDate: '2026-12-25',
          serverNow: nowIso,
          expiresAt: '2026-12-25T06:35:00Z',
          booking: {
            id: 102,
            ticketNumber: 2,
            guestName: 'Lan',
            overallStatus: 'WAITING',
            activeSessionId: 201,
            allSessionsFinished: false,
            sessions: [
              {
                id: 201,
                sequenceOrder: 1,
                roomId: 1,
                roomName: 'Botanical Room',
                roomDescription: 'Natural morning light',
                roomBackdropTheme: 'Green Leaves',
                scheduledStart: '10:10',
                scheduledEnd: '10:20',
                durationMinutes: 10,
                status: 'WAITING',
                startedAt: null,
                finishedAt: null,
                queuePosition: 1,
                estimatedWaitMinutes: 8,
              },
              {
                id: 202,
                sequenceOrder: 2,
                roomId: 2,
                roomName: 'Velvet Room',
                roomDescription: 'Warm cinema lamps',
                roomBackdropTheme: 'Deep Burgundy',
                scheduledStart: '10:20',
                scheduledEnd: '10:35',
                durationMinutes: 15,
                status: 'WAITING',
                startedAt: null,
                finishedAt: null,
                queuePosition: 0,
                estimatedWaitMinutes: 18,
              },
            ],
          },
          survey,
          rating,
          feedback,
          feedbackSubmitted,
        };
      }

      if (phase === 'on_air') {
        return {
          token,
          studioName: 'Sunny Garden Studio',
          dayDate: '2026-12-25',
          serverNow: nowIso,
          expiresAt: '2026-12-25T06:35:00Z',
          booking: {
            id: 102,
            ticketNumber: 2,
            guestName: 'Lan',
            overallStatus: 'ON_AIR',
            activeSessionId: 201,
            allSessionsFinished: false,
            sessions: [
              {
                id: 201,
                sequenceOrder: 1,
                roomId: 1,
                roomName: 'Botanical Room',
                roomDescription: 'Natural morning light',
                roomBackdropTheme: 'Green Leaves',
                scheduledStart: '10:10',
                scheduledEnd: '10:20',
                durationMinutes: 10,
                status: 'ON_AIR',
                startedAt: startedFiveMinAgo,
                finishedAt: null,
                queuePosition: 0,
                estimatedWaitMinutes: 0,
              },
              {
                id: 202,
                sequenceOrder: 2,
                roomId: 2,
                roomName: 'Velvet Room',
                roomDescription: 'Warm cinema lamps',
                roomBackdropTheme: 'Deep Burgundy',
                scheduledStart: '10:20',
                scheduledEnd: '10:35',
                durationMinutes: 15,
                status: 'WAITING',
                startedAt: null,
                finishedAt: null,
                queuePosition: 0,
                estimatedWaitMinutes: 5,
              },
            ],
          },
          survey,
          rating,
          feedback,
          feedbackSubmitted,
        };
      }

      if (phase === 'remind') {
        return {
          token,
          studioName: 'Sunny Garden Studio',
          dayDate: '2026-12-25',
          serverNow: nowIso,
          expiresAt: '2026-12-25T06:35:00Z',
          booking: {
            id: 102,
            ticketNumber: 2,
            guestName: 'Lan',
            overallStatus: 'REMIND',
            activeSessionId: 201,
            allSessionsFinished: false,
            sessions: [
              {
                id: 201,
                sequenceOrder: 1,
                roomId: 1,
                roomName: 'Botanical Room',
                roomDescription: 'Natural morning light',
                roomBackdropTheme: 'Green Leaves',
                scheduledStart: '10:10',
                scheduledEnd: '10:20',
                durationMinutes: 10,
                status: 'REMIND',
                startedAt: startedFiveMinAgo,
                finishedAt: null,
                queuePosition: 0,
                estimatedWaitMinutes: 0,
              },
              {
                id: 202,
                sequenceOrder: 2,
                roomId: 2,
                roomName: 'Velvet Room',
                roomDescription: 'Warm cinema lamps',
                roomBackdropTheme: 'Deep Burgundy',
                scheduledStart: '10:20',
                scheduledEnd: '10:35',
                durationMinutes: 15,
                status: 'WAITING',
                startedAt: null,
                finishedAt: null,
                queuePosition: 0,
                estimatedWaitMinutes: 2,
              },
            ],
          },
          survey,
          rating,
          feedback,
          feedbackSubmitted,
        };
      }

      return {
        token,
        studioName: 'Sunny Garden Studio',
        dayDate: '2026-12-25',
        serverNow: nowIso,
        expiresAt: '2026-12-25T06:35:00Z',
        booking: {
          id: 102,
          ticketNumber: 2,
          guestName: 'Lan',
          overallStatus: 'DONE',
          activeSessionId: 202,
          allSessionsFinished: true,
          sessions: [
            {
              id: 201,
              sequenceOrder: 1,
              roomId: 1,
              roomName: 'Botanical Room',
              roomDescription: 'Natural morning light',
              roomBackdropTheme: 'Green Leaves',
              scheduledStart: '10:10',
              scheduledEnd: '10:20',
              durationMinutes: 10,
              status: 'DONE',
              startedAt: startedFiveMinAgo,
              finishedAt: finishedTwoMinAgo,
              queuePosition: 0,
              estimatedWaitMinutes: 0,
            },
            {
              id: 202,
              sequenceOrder: 2,
              roomId: 2,
              roomName: 'Velvet Room',
              roomDescription: 'Warm cinema lamps',
              roomBackdropTheme: 'Deep Burgundy',
              scheduledStart: '10:20',
              scheduledEnd: '10:35',
              durationMinutes: 15,
              status: 'DONE',
              startedAt: startedFiveMinAgo,
              finishedAt: finishedTwoMinAgo,
              queuePosition: 0,
              estimatedWaitMinutes: 0,
            },
          ],
        },
        survey,
        rating,
        feedback,
        feedbackSubmitted,
      };
    };

    await page.route(`**/api/guest/${token}`, (route) => {
      if (forceOffline) return route.abort('failed');
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(buildPayload()),
      });
    });

    await page.route(`**/api/guest/${token}/profile`, async (route) => {
      const body = route.request().postDataJSON();
      const p = body.profile;
      survey = {
        name: p.name || null,
        firstVisit: p.firstVisit ?? null,
        source: p.source || null,
        social: p.social || null,
        submitted: true,
      };
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ ok: true, survey }),
      });
    });

    await page.route(`**/api/guest/${token}/rating`, async (route) => {
      const body = route.request().postDataJSON();
      rating = body.rating;
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ ok: true, rating }),
      });
    });

    await page.route(`**/api/guest/${token}/feedback`, async (route) => {
      const body = route.request().postDataJSON();
      feedback = (body.feedback ?? '').trim();
      feedbackSubmitted = true;
      feedbackSubmissions.push(feedback);
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ ok: true, feedback, feedbackSubmitted: true }),
      });
    });

    await page.goto(`/guest?token=${token}`);

    // 1) Lands immediately on live queue status (no forced onboarding wizard!)
    await expect(page.getByRole('heading', { level: 1, name: 'Sunny Garden Studio' })).toBeVisible();
    await expect(page.getByTestId('guest-ticket-number')).toHaveText('#2');
    await expect(page.getByTestId('guest-status-badge')).toContainText('Đang chờ lượt');
    await expect(page.getByTestId('guest-hero-card')).toContainText('Còn 1 lượt trước bạn');
    await expect(page.getByTestId('guest-wait-metrics')).toContainText('10:10–10:20 GMT+7');

    // Multi-room itinerary highlights active Session 1
    await expect(page.getByTestId('guest-itinerary-session-201')).toHaveAttribute('aria-current', 'step');
    await expect(page.getByTestId('guest-itinerary-card')).toContainText('Botanical Room');
    await expect(page.getByTestId('guest-itinerary-card')).toContainText('Velvet Room');

    // 2) Opt-in sound/vibration alert toggle works
    const alertToggle = page.getByTestId('guest-alert-toggle');
    await expect(alertToggle).toHaveAttribute('aria-pressed', 'false');
    await alertToggle.click();
    await expect(alertToggle).toHaveAttribute('aria-pressed', 'true');

    // 3) Optional waiting survey saves and can be re-edited cleanly without lock
    await page.locator('#guest-survey-name').fill('Lan Xinh');
    await page.getByRole('button', { name: 'Đúng, lần đầu của mình' }).click();
    await page.locator('#guest-survey-source').selectOption('social_media');
    await page.locator('#guest-survey-social').selectOption('Instagram');
    await page.getByTestId('guest-survey-submit').click();
    await expect(page.getByTestId('guest-survey-saved')).toBeVisible();
    expect(survey.source).toBe('social_media');
    expect(survey.social).toBe('Instagram');

    // Edit and re-save survey
    await page.locator('#guest-survey-source').selectOption('friends');
    await page.getByTestId('guest-survey-submit').click();
    await expect(page.getByTestId('guest-survey-saved')).toBeVisible();
    expect(survey.source).toBe('friends');

    // WCAG 2.1 AA check on mobile waiting view
    await assertNoSeriousAxeViolations(page);

    // 4) Language toggle VI -> EN
    await page.getByRole('button', { name: /EN — English/ }).click();
    await expect(page.getByTestId('guest-status-badge')).toContainText('Waiting');
    await expect(page.getByTestId('guest-hero-card')).toContainText('1 turns ahead of you');

    // 5) Transition to ON_AIR -> live remaining countdown & polite aria-live update
    phase = 'on_air';
    await expect(page.getByTestId('guest-status-badge')).toContainText('On air', { timeout: 8000 });
    await expect(page.getByTestId('guest-shoot-countdown')).toBeVisible();
    await expect(page.getByTestId('guest-live-announcer')).toContainText('Botanical Room');

    // 6) Transition to REMIND -> warm wrap-up message, NEVER regresses to "Come in now!"
    phase = 'remind';
    await expect(page.getByTestId('guest-status-badge')).toContainText('Wrapping up', { timeout: 8000 });
    await expect(page.getByTestId('guest-hero-card')).toContainText('Your session is wrapping up');
    await expect(page.getByTestId('guest-hero-card')).not.toContainText('Come in now');
    await expect(page.getByTestId('guest-hero-card')).not.toContainText('Mời vào');
    await assertNoSeriousAxeViolations(page);

    // 7) Transient network drop shows connection-lost Retry banner WITHOUT wiping loaded view
    forceOffline = true;
    await expect(page.getByTestId('guest-offline-banner')).toBeVisible({ timeout: 8000 });
    await expect(page.getByTestId('guest-hero-card')).toBeVisible();
    await expect(page.getByTestId('guest-not-found-card')).toHaveCount(0);

    // Recover via Retry button -> advances directly to DONE state
    forceOffline = false;
    phase = 'done';
    await page.getByTestId('guest-offline-banner').getByRole('button', { name: 'Retry' }).click();
    await expect(page.getByTestId('guest-offline-banner')).toHaveCount(0);

    // 8) All sessions finished -> automatic 3-emoji rating + properly clearable feedback
    await expect(page.getByTestId('guest-rating-card')).toBeVisible();
    await page.getByTestId('guest-rating-happy').click();
    await expect(page.getByTestId('guest-rating-happy')).toHaveAttribute('aria-pressed', 'true');
    await expect(page.getByTestId('guest-rating-saved')).toBeVisible();

    const feedbackBox = page.locator('#guest-feedback-input');
    await feedbackBox.fill('Such a warm and bright studio!');
    await page.getByTestId('guest-feedback-submit').click();
    await expect(page.getByTestId('guest-feedback-status')).toContainText('saved');
    expect(feedbackSubmissions[0]).toBe('Such a warm and bright studio!');

    // Clear feedback cleanly to empty string!
    await page.getByTestId('guest-feedback-clear').click();
    await expect(feedbackBox).toHaveValue('');
    await expect(page.getByTestId('guest-feedback-status')).toContainText('cleared');
    expect(feedbackSubmissions[1]).toBe('');

    // WCAG 2.1 AA check on completed rating/feedback view
    await assertNoSeriousAxeViolations(page);
  });

  test('Mobile (375x812): Friendly 410 expired screen, initial offline Retry screen, VI|EN toggle, and WCAG 2.1 AA', async ({
    page,
  }) => {
    await page.setViewportSize({ width: 375, height: 812 });

    await page.route('**/api/guest/expired-token-1234', (route) =>
      route.fulfill({
        status: 410,
        contentType: 'application/json',
        body: JSON.stringify({
          code: 'QR_LINK_EXPIRED',
          params: {},
          message: 'Expired',
        }),
      }),
    );

    await page.goto('/guest?token=expired-token-1234');
    await expect(page.getByTestId('guest-expired-card')).toBeVisible();
    await expect(page.getByTestId('guest-expired-card')).toContainText('Liên kết QR này đã hết hạn');
    await assertNoSeriousAxeViolations(page);

    // Switch to English and confirm warm expired copy
    await page.getByRole('button', { name: /EN — English/ }).click();
    await expect(page.getByTestId('guest-expired-card')).toContainText('This QR Link has expired');
    await assertNoSeriousAxeViolations(page);

    // Initial network drop shows Retry screen (not false "not found"!)
    await page.route('**/api/guest/offline-token-1234', (route) => route.abort('failed'));
    await page.goto('/guest?token=offline-token-1234');
    await expect(page.getByTestId('guest-offline-initial')).toBeVisible();
    await expect(page.getByTestId('guest-not-found-card')).toHaveCount(0);
    await expect(page.getByTestId('guest-offline-initial').getByRole('button', { name: 'Retry' })).toBeVisible();
  });
});
