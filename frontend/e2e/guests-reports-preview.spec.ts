import { test, expect, type Page } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';

async function assertNoSeriousAxeViolations(page: Page, contextLabel: string) {
  const results = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
    .analyze();
  const serious = results.violations.filter(
    (v) => v.impact === 'critical' || v.impact === 'serious',
  );
  expect(
    serious,
    `WCAG 2.1 AA violation(s) in ${contextLabel}:\n${JSON.stringify(serious, null, 2)}`,
  ).toEqual([]);
}

const STUDIO_SETTINGS = {
  id: 80,
  name: 'Favori Blossom Studio',
  defaultOpenTime: '09:00',
  defaultCloseTime: '21:00',
  cleaningIntervalMinutes: 120,
  cleaningChecklist: ['Lau gương phòng chụp', 'Sắp xếp phụ kiện'],
};

const OPERATING_DAY = {
  id: 800,
  studioId: 80,
  dayDate: '2026-12-26',
  openTime: '09:00',
  closeTime: '21:00',
  nextTicketNumber: 3,
  revision: 4,
  serverNow: '2026-12-26T04:00:00Z',
  timezone: 'Asia/Ho_Chi_Minh',
};

const ROOMS = [
  {
    id: 1,
    studioId: 80,
    name: 'Phòng Vườn',
    description: 'Ánh sáng tự nhiên, phù hợp nhóm 1–4 khách',
    backdropTheme: 'Xanh thực vật',
    defaultDurationMinutes: 10,
    active: true,
    displayOrder: 0,
  },
  {
    id: 2,
    studioId: 80,
    name: 'Phòng Retro',
    description: 'Phông nền film 90s cổ điển',
    backdropTheme: 'Tông kem ấm',
    defaultDurationMinutes: 15,
    active: false,
    displayOrder: 1,
  },
];

const GUESTS_DATASET = [
  {
    bookingId: 502,
    dayDate: '2026-12-26',
    isToday: true,
    ticketNumber: 2,
    guestName: 'Huy Trần',
    profileName: null,
    staffNote: 'Mang theo mèo nhỏ',
    roomsVisited: [{ roomId: 1, name: 'Phòng Vườn', archived: false }],
    sessionStatuses: ['WAITING'],
    sessionCount: 1,
    hasQrLink: true,
    firstVisit: false,
    source: 'friends',
    social: null,
    rating: null,
    feedback: '',
    createdAt: '2026-12-26T03:15:00Z',
  },
  {
    bookingId: 501,
    dayDate: '2026-12-25',
    isToday: false,
    ticketNumber: 1,
    guestName: 'Lan Nguyễn',
    profileName: 'Lan',
    staffNote: 'Sinh nhật bạn thân',
    roomsVisited: [
      { roomId: 1, name: 'Phòng Vườn', archived: false },
      { roomId: 2, name: 'Phòng Retro', archived: true },
    ],
    sessionStatuses: ['DONE', 'DONE'],
    sessionCount: 2,
    hasQrLink: true,
    firstVisit: true,
    source: 'social_media',
    social: 'Instagram',
    rating: 'happy',
    feedback: 'Ánh sáng rất đẹp, nhân viên dễ thương!',
    createdAt: '2026-12-25T03:00:00Z',
  },
];

const REPORT_PAYLOAD = {
  from: '2026-12-20',
  to: '2026-12-26',
  today: '2026-12-26',
  timezone: 'Asia/Ho_Chi_Minh',
  serverNow: '2026-12-26T04:00:00Z',
  studioName: STUDIO_SETTINGS.name,
  bookings: { total: 5, withQrLink: 3, multiSession: 1 },
  sessions: {
    total: 6,
    done: 3,
    canceled: 1,
    noShow: 1,
    waiting: 1,
    onAir: 0,
    remind: 0,
    completionRate: 50,
  },
  rooms: [
    {
      roomId: 1,
      name: 'Phòng Vườn',
      archived: false,
      backdropTheme: 'Xanh thực vật',
      totalSessions: 4,
      done: 2,
      canceled: 1,
      noShow: 0,
      waiting: 1,
      onAir: 0,
      remind: 0,
      completedMinutes: 20,
      scheduledMinutes: 40,
    },
    {
      roomId: 2,
      name: 'Phòng Retro',
      archived: true,
      backdropTheme: 'Tông kem ấm',
      totalSessions: 2,
      done: 1,
      canceled: 0,
      noShow: 1,
      waiting: 0,
      onAir: 0,
      remind: 0,
      completedMinutes: 15,
      scheduledMinutes: 30,
    },
  ],
  ratings: { happy: 2, neutral: 1, sad: 0, unrated: 2, ratedTotal: 3 },
  sources: [
    { key: 'social_media', count: 2 },
    { key: 'friends', count: 1 },
  ],
  socials: [{ key: 'Instagram', count: 2 }],
  firstVisit: { yes: 2, no: 1, unknown: 2 },
  staffShifts: [
    {
      accountId: 12,
      displayName: 'Mia Staff',
      role: 'STAFF',
      active: true,
      daysWorked: 2,
      shiftEventsCount: 4,
      workedMinutes: 450,
      workedHours: 7.5,
      currentlyOnDuty: true,
    },
  ],
  dailyBreakdown: [
    {
      dayDate: '2026-12-25',
      bookings: 3,
      sessionsTotal: 4,
      done: 2,
      canceled: 1,
      noShow: 1,
      workedMinutes: 360,
    },
    {
      dayDate: '2026-12-26',
      bookings: 2,
      sessionsTotal: 2,
      done: 1,
      canceled: 0,
      noShow: 0,
      workedMinutes: 90,
    },
  ],
};

async function installStudioMocks(
  page: Page,
  role: 'OWNER_ADMIN' | 'CO_ADMIN' | 'STAFF',
  opts?: { onCsvExport?: (url: string) => void; onGuestsQuery?: (url: string) => void },
) {
  await page.route('**/api/auth/me', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        authenticated: true,
        account: {
          id: role === 'STAFF' ? 12 : 1,
          studioId: 80,
          loginId: role === 'STAFF' ? 'mia.staff' : 'owner@blossom.vn',
          displayName: role === 'STAFF' ? 'Mia Staff' : 'Minh Anh',
          role,
          active: true,
        },
        studio: {
          id: STUDIO_SETTINGS.id,
          name: STUDIO_SETTINGS.name,
          defaultOpenTime: STUDIO_SETTINGS.defaultOpenTime,
          defaultCloseTime: STUDIO_SETTINGS.defaultCloseTime,
        },
      }),
    }),
  );

  await page.route('**/api/studio/settings', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify(STUDIO_SETTINGS),
    }),
  );

  await page.route('**/api/operating-day/today', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify(OPERATING_DAY),
    }),
  );

  await page.route('**/api/rooms**', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ rooms: ROOMS }),
    }),
  );

  await page.route('**/api/cleaning/status', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        operatingDayId: 800,
        dayDate: '2026-12-26',
        timezone: 'Asia/Ho_Chi_Minh',
        serverNow: '2026-12-26T04:00:00Z',
        revision: 4,
        openTime: '09:00',
        closeTime: '21:00',
        withinOperatingHours: true,
        intervalMinutes: 120,
        checklist: STUDIO_SETTINGS.cleaningChecklist,
        status: 'UPCOMING',
        isDue: false,
        nextDueAt: '2026-12-26T05:00:00Z',
        nextDueTime: '12:00',
        snoozedUntil: null,
        snoozedUntilTime: null,
        activeTask: null,
        history: [],
      }),
    }),
  );

  await page.route('**/api/shifts/today', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        operatingDayId: 800,
        dayDate: '2026-12-26',
        timezone: 'Asia/Ho_Chi_Minh',
        serverNow: '2026-12-26T04:00:00Z',
        revision: 4,
        onDutyCount: 1,
        onDuty: [
          {
            accountId: 12,
            displayName: 'Mia Staff',
            role: 'STAFF',
            checkedInAt: '2026-12-26T02:30:00Z',
            checkedInTime: '09:30',
            recordedById: 12,
            recordedByName: 'Mia Staff',
          },
        ],
        members: [
          {
            accountId: 1,
            displayName: 'Minh Anh',
            role: 'OWNER_ADMIN',
            active: true,
            onDuty: false,
            checkedInAt: null,
            checkedInTime: null,
            workedMinutesToday: 0,
          },
          {
            accountId: 12,
            displayName: 'Mia Staff',
            role: 'STAFF',
            active: true,
            onDuty: true,
            checkedInAt: '2026-12-26T02:30:00Z',
            checkedInTime: '09:30',
            workedMinutesToday: 90,
          },
        ],
        events: [
          {
            id: 1,
            accountId: 12,
            accountName: 'Mia Staff',
            action: 'IN',
            recordedById: 12,
            recordedByName: 'Mia Staff',
            recordedAt: '2026-12-26T02:30:00Z',
            recordedTime: '09:30',
          },
        ],
        myStatus: {
          accountId: role === 'STAFF' ? 12 : 1,
          onDuty: role === 'STAFF',
          checkedInAt: role === 'STAFF' ? '2026-12-26T02:30:00Z' : null,
          checkedInTime: role === 'STAFF' ? '09:30' : null,
          workedMinutesToday: role === 'STAFF' ? 90 : 0,
        },
      }),
    }),
  );

  await page.route('**/api/team/accounts**', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        accounts: [
          {
            id: 1,
            studioId: 80,
            loginId: 'owner@blossom.vn',
            displayName: 'Minh Anh',
            role: 'OWNER_ADMIN',
            active: true,
          },
          {
            id: 12,
            studioId: 80,
            loginId: 'mia.staff',
            displayName: 'Mia Staff',
            role: 'STAFF',
            active: true,
          },
        ],
      }),
    }),
  );

  await page.route('**/api/board**', (route) => {
    const url = route.request().url();
    if (url.includes('/api/board/bookings/502/qr')) {
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          token: 'TodayQrToken502abcdefgh',
          url: 'http://127.0.0.1:3108/guest?token=TodayQrToken502abcdefgh',
          bookingId: 502,
          ticketNumber: 2,
          guestName: 'Huy Trần',
          expiresAt: '2026-12-26T07:10:00Z',
          created: false,
        }),
      });
    }
    return route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        unchanged: false,
        operatingDay: OPERATING_DAY,
        rooms: ROOMS.filter((r) => r.active),
        bookings: [
          {
            id: 502,
            studioId: 80,
            operatingDayId: 800,
            ticketNumber: 2,
            guestName: 'Huy Trần',
            staffNote: 'Mang theo mèo nhỏ',
            sessionIds: [701],
            overrunWarning: false,
          },
        ],
        sessions: [
          {
            id: 701,
            studioId: 80,
            operatingDayId: 800,
            bookingId: 502,
            ticketNumber: 2,
            guestName: 'Huy Trần',
            roomId: 1,
            roomName: 'Phòng Vườn',
            sequenceOrder: 1,
            scheduledStart: '11:00',
            scheduledEnd: '11:10',
            durationMinutes: 10,
            status: 'WAITING',
            startedAt: null,
            finishedAt: null,
            overrideUsed: false,
            overrunWarning: false,
          },
        ],
        nextGuestReminders: [],
        overrunBookingIds: [],
        overrunSessionIds: [],
        revision: 4,
        serverNow: OPERATING_DAY.serverNow,
      }),
    });
  });

  await page.route('**/api/guests**', (route) => {
    const url = new URL(route.request().url());
    opts?.onGuestsQuery?.(route.request().url());
    const from = url.searchParams.get('from') || '2026-12-26';
    const to = url.searchParams.get('to') || '2026-12-26';
    const q = (url.searchParams.get('q') || '').trim().toLowerCase();
    const rating = (url.searchParams.get('rating') || '').trim().toLowerCase();

    const filtered = GUESTS_DATASET.filter((row) => {
      if (role === 'STAFF' && !row.isToday) return false;
      if (role !== 'STAFF' && (row.dayDate < from || row.dayDate > to)) return false;
      if (rating === 'unrated' && row.rating !== null) return false;
      if (rating && rating !== 'unrated' && row.rating !== rating) return false;
      if (q) {
        const hay = [
          row.guestName,
          row.staffNote,
          `#${row.ticketNumber}`,
          row.feedback,
          ...row.roomsVisited.map((r) => r.name),
        ]
          .join(' ')
          .toLowerCase();
        if (!hay.includes(q)) return false;
      }
      return true;
    });

    return route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        from: role === 'STAFF' ? '2026-12-26' : from,
        to: role === 'STAFF' ? '2026-12-26' : to,
        today: '2026-12-26',
        timezone: 'Asia/Ho_Chi_Minh',
        serverNow: OPERATING_DAY.serverNow,
        totalCount: filtered.length,
        guests: filtered,
      }),
    });
  });

  await page.route('**/api/admin/reports/export.csv**', (route) => {
    opts?.onCsvExport?.(route.request().url());
    return route.fulfill({
      status: 200,
      headers: {
        'Content-Type': 'text/csv; charset=utf-8',
        'Content-Disposition': 'attachment; filename="favori-report-2026-12-20_to_2026-12-26.csv"',
      },
      body: '\uFEFFSection,Metric,Value\r\nSummary,Studio,Favori Blossom Studio\r\n',
    });
  });

  await page.route('**/api/admin/reports**', (route) => {
    if (route.request().url().includes('export.csv')) return route.fallback();
    return route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify(REPORT_PAYLOAD),
    });
  });
}

test.describe('Ticket 08: Guests Directory, Daily Reports, Guest Screen Preview & Full WCAG 2.1 AA Sweep', () => {
  test('Admin: Guests & Feedback multi-day filter, search, rating filter, quick QR modal, Daily Reports + CSV export, and Guest Screen Preview', async ({
    page,
  }) => {
    let csvExportUrl = '';
    await installStudioMocks(page, 'OWNER_ADMIN', {
      onCsvExport: (url) => {
        csvExportUrl = url;
      },
    });

    await page.goto('/');
    await page.getByRole('button', { name: /EN — English/ }).click();

    const visibleNav = page.locator('nav:visible');

    // 1. Navigate to Guests & Feedback
    await visibleNav.getByRole('link', { name: 'Guests & Feedback' }).click();
    await expect(page.getByRole('heading', { name: 'Guests & Feedback' })).toBeVisible();

    // Default today shows Huy Trần (#2)
    await expect(page.getByTestId('guest-row-502')).toBeVisible();
    await expect(page.getByTestId('guest-row-501')).toHaveCount(0);

    // Quick Open QR button on today's Booking opens BookingQrModal
    await page.getByTestId('guest-row-qr-btn-502').click();
    await expect(page.getByTestId('booking-qr-modal')).toBeVisible();
    await expect(page.getByTestId('booking-qr-preview-link')).toHaveAttribute(
      'href',
      /TodayQrToken502abcdefgh/,
    );
    await page.getByRole('button', { name: 'Close' }).first().click();
    await expect(page.getByTestId('booking-qr-modal')).toHaveCount(0);

    // Multi-day preset (Last 7 days) reveals Lan Nguyễn (chained 2-Room Booking, ONE unified row, archived Room badge)
    await page.getByRole('button', { name: 'Last 7 days' }).click();
    await expect(page.getByTestId('guest-row-501')).toBeVisible();
    await expect(page.getByTestId('guest-row-502')).toBeVisible();
    await expect(page.getByTestId('guest-row-501')).toContainText('Phòng Retro');
    await expect(page.getByTestId('guest-room-archived-badge')).toBeVisible();

    // Rating filter = Happy shows only Lan
    await page.getByTestId('guests-rating-filter').selectOption('happy');
    await expect(page.getByTestId('guest-row-501')).toBeVisible();
    await expect(page.getByTestId('guest-row-502')).toHaveCount(0);

    // Inline date range validation (from > to)
    await page.getByTestId('guests-from-date').fill('2026-12-28');
    await page.getByTestId('guests-to-date').fill('2026-12-25');
    await page.getByTestId('guests-apply-filter-btn').click();
    await expect(page.locator('.inline-alert[role="alert"]')).toContainText('Start date must be on or before end date');

    await assertNoSeriousAxeViolations(page, 'Admin Guests & Feedback (EN)');

    // 2. Navigate to Studio Admin -> Daily Reports
    await visibleNav.getByRole('link', { name: 'Studio Admin' }).click();
    // Owner Admin sees Danger Zone on default Rooms & Hours tab
    await expect(page.getByTestId('studio-danger-zone')).toBeVisible();

    await page.getByRole('tab', { name: 'Daily Reports' }).click();
    await expect(page.getByTestId('daily-reports-panel')).toBeVisible();
    await expect(page.getByTestId('kpi-bookings-total')).toHaveText('5');
    await expect(page.getByTestId('kpi-sessions-done')).toHaveText('3 / 6');
    await expect(page.getByTestId('report-room-archived-badge')).toBeVisible();
    await expect(page.getByTestId('reports-shifts-table')).toContainText('Mia Staff');
    await expect(page.getByTestId('reports-shifts-table')).toContainText('7.5h');

    // Changing date inputs and clicking Export CSV immediately exports the visible date range
    await page.locator('#report-from-date').fill('2026-12-20');
    await page.locator('#report-to-date').fill('2026-12-26');
    await page.getByTestId('reports-export-csv-btn').click();
    await expect.poll(() => csvExportUrl).toContain('/api/admin/reports/export.csv?from=2026-12-20&to=2026-12-26');

    await assertNoSeriousAxeViolations(page, 'Admin Daily Reports (EN)');

    // 3. Navigate to Studio Admin -> Guest Screen Preview
    await page.getByRole('tab', { name: 'Guest Screen Preview' }).click();
    await expect(page.getByTestId('guest-screen-preview-panel')).toBeVisible();
    await expect(page.getByTestId('guest-customization-slot')).toBeVisible();

    // Switch through all 6 preview states on the real GuestQueueView
    await page.getByTestId('preview-state-upNext').click();
    await expect(page.getByTestId('guest-status-badge')).toContainText("You're up next");

    await page.getByTestId('preview-state-onAir').click();
    await expect(page.getByTestId('guest-shoot-countdown')).toBeVisible();

    await page.getByTestId('preview-state-remind').click();
    await expect(page.getByTestId('guest-remind-copy')).toBeVisible();

    await page.getByTestId('preview-state-finished').click();
    await expect(page.getByTestId('guest-rating-card')).toBeVisible();

    await page.getByTestId('preview-state-chained').click();
    await expect(page.getByTestId('guest-itinerary-card')).toContainText('Session 2 of 2');
    await expect(page.getByTestId('guest-itinerary-card')).toContainText('Retro Room');

    await assertNoSeriousAxeViolations(page, 'Admin Guest Screen Preview (EN)');
  });

  test('Staff: Today-only Guests directory lock and Guest Screen Preview inside Studio Admin (admin tabs hidden)', async ({
    page,
  }) => {
    await installStudioMocks(page, 'STAFF');
    await page.goto('/');
    await page.getByRole('button', { name: /EN — English/ }).click();

    const visibleNav = page.locator('nav:visible');
    await expect(visibleNav.getByRole('link')).toHaveCount(4);
    await expect(visibleNav.getByRole('link', { name: 'Studio Admin' })).toBeVisible();

    await visibleNav.getByRole('link', { name: 'Guests & Feedback' }).click();
    await expect(page.getByTestId('guests-today-lock-badge')).toContainText('2026-12-26');
    await expect(page.getByTestId('guests-from-date')).toHaveCount(0);
    await expect(page.getByTestId('guest-row-502')).toBeVisible();
    await expect(page.getByTestId('guest-row-501')).toHaveCount(0);

    await assertNoSeriousAxeViolations(page, 'Staff Guests & Feedback (EN)');

    // Staff opens Guest Screen Preview inside Studio Admin (only Guest Screen Preview tab is visible)
    await visibleNav.getByRole('link', { name: 'Studio Admin' }).click();
    await expect(page.getByRole('tab', { name: 'Guest Screen Preview' })).toBeVisible();
    await expect(page.getByRole('tab', { name: 'Rooms & Hours' })).toHaveCount(0);
    await expect(page.getByRole('tab', { name: 'Team' })).toHaveCount(0);
    await expect(page.getByRole('tab', { name: 'Daily Reports' })).toHaveCount(0);
    await expect(page.getByTestId('studio-danger-zone')).toHaveCount(0);
    await expect(page.getByTestId('guest-screen-preview-panel')).toBeVisible();
    await page.getByTestId('preview-state-finished').click();
    await expect(page.getByTestId('guest-rating-card')).toBeVisible();

    await assertNoSeriousAxeViolations(page, 'Staff Guest Screen Preview (EN)');
  });

  test('Owner Admin Danger Zone deletes Studio after name confirmation and logs out cleanly', async ({
    page,
  }) => {
    let deleteCalled = false;
    await installStudioMocks(page, 'OWNER_ADMIN');
    await page.route('**/api/studio', (route) => {
      if (route.request().method() === 'DELETE') {
        deleteCalled = true;
        return route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify({ ok: true }),
        });
      }
      return route.fallback();
    });

    await page.goto('/');
    await page.getByRole('button', { name: /EN — English/ }).click();

    await page.locator('nav:visible').getByRole('link', { name: 'Studio Admin' }).click();
    await expect(page.getByTestId('studio-danger-zone')).toBeVisible();
    await page.getByTestId('delete-studio-open-btn').click();
    await expect(page.getByTestId('delete-studio-confirm-input')).toBeVisible();
    await page.getByTestId('delete-studio-confirm-input').fill(STUDIO_SETTINGS.name);
    await page.getByRole('button', { name: 'Delete Studio permanently' }).click();

    await expect.poll(() => deleteCalled).toBe(true);
    await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible();
  });

  test('Full-App WCAG 2.1 AA regression sweep in both VI and EN across all 4 sections & Studio Admin tabs', async ({
    page,
  }) => {
    await installStudioMocks(page, 'OWNER_ADMIN');
    await page.goto('/');

    const visibleNav = page.locator('nav:visible');

    // Sweep in default Vietnamese (VI)
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await assertNoSeriousAxeViolations(page, 'Queue Board (VI)');

    await visibleNav.getByRole('link', { name: 'Ca làm & Dọn dẹp' }).click();
    await expect(page.getByRole('heading', { name: 'Ca làm & Dọn dẹp' })).toBeVisible();
    await assertNoSeriousAxeViolations(page, 'Shifts & Cleaning (VI)');

    await visibleNav.getByRole('link', { name: 'Khách & Phản hồi' }).click();
    await expect(page.getByTestId('guest-row-502')).toBeVisible();
    await assertNoSeriousAxeViolations(page, 'Guests & Feedback (VI)');

    await visibleNav.getByRole('link', { name: 'Quản trị Studio' }).click();
    await expect(page.getByRole('heading', { name: 'Quản trị Studio' })).toBeVisible();
    await assertNoSeriousAxeViolations(page, 'Studio Admin Rooms & Hours (VI)');

    await page.getByRole('tab', { name: 'Đội ngũ' }).click();
    await assertNoSeriousAxeViolations(page, 'Studio Admin Team (VI)');

    await page.getByRole('tab', { name: 'Báo cáo ngày' }).click();
    await expect(page.getByTestId('kpi-bookings-total')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Tải lại' })).toBeEnabled();
    await assertNoSeriousAxeViolations(page, 'Studio Admin Daily Reports (VI)');

    await page.getByRole('tab', { name: 'Xem trước màn hình Khách' }).click();
    await expect(page.getByTestId('guest-screen-preview-panel')).toBeVisible();
    await assertNoSeriousAxeViolations(page, 'Studio Admin Guest Screen Preview (VI)');

    // Switch to English (EN) and sweep core sections
    await page.getByRole('button', { name: /EN — English/ }).click();
    await expect(page.getByRole('heading', { name: 'Studio Admin' })).toBeVisible();
    await assertNoSeriousAxeViolations(page, 'Studio Admin Guest Screen Preview (EN)');

    await visibleNav.getByRole('link', { name: 'Queue Board' }).click();
    await assertNoSeriousAxeViolations(page, 'Queue Board (EN)');

    await visibleNav.getByRole('link', { name: 'Shifts & Cleaning' }).click();
    await assertNoSeriousAxeViolations(page, 'Shifts & Cleaning (EN)');
  });
});
