import { test, expect } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';

interface MockShiftEvent {
  id: number;
  accountId: number;
  accountName: string;
  action: 'IN' | 'OUT';
  recordedById: number;
  recordedByName: string;
  recordedAt: string;
  recordedTime: string;
}

interface MockMember {
  accountId: number;
  displayName: string;
  role: 'OWNER_ADMIN' | 'CO_ADMIN' | 'STAFF';
  active: boolean;
  onDuty: boolean;
  checkedInAt: string | null;
  checkedInTime: string | null;
  workedMinutesToday: number;
}

interface MockCleaningHistory {
  id: number;
  status: 'DONE';
  dueAt: string;
  dueTime: string;
  completedById: number;
  completedByName: string;
  completedAt: string;
  completedTime: string;
  checklist: string[];
}

test.describe('Ticket 07: Shifts & Shared Persisted Cleaning Tasks', () => {
  test('Staff sees honest 0-staff state, snoozes & completes shared due Cleaning Task, clocks in/out with real GMT+7 time, and passes WCAG 2.1 AA', async ({
    page,
  }) => {
    const staffAccount = {
      id: 5,
      studioId: 30,
      loginId: 'mia.staff',
      displayName: 'Mia Staff',
      role: 'STAFF' as const,
      active: true,
    };

    let revision = 0;
    let nextEventId = 1;
    const events: MockShiftEvent[] = [];
    const members: MockMember[] = [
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
        accountId: 5,
        displayName: 'Mia Staff',
        role: 'STAFF',
        active: true,
        onDuty: false,
        checkedInAt: null,
        checkedInTime: null,
        workedMinutesToday: 0,
      },
    ];

    let cleaningState: 'DUE' | 'SNOOZED' | 'UPCOMING' = 'DUE';
    let snoozedUntilTime: string | null = null;
    const checklist = ['Sweep studio floor', 'Tidy props & backdrops', 'Wipe mirrors & shelves'];
    const cleaningHistory: MockCleaningHistory[] = [];

    const buildShiftsPayload = (changed?: boolean) => {
      const onDuty = members
        .filter((m) => m.onDuty)
        .map((m) => ({
          accountId: m.accountId,
          displayName: m.displayName,
          role: m.role,
          checkedInAt: m.checkedInAt,
          checkedInTime: m.checkedInTime,
          recordedById: m.accountId,
          recordedByName: m.displayName,
        }));
      const mine = members.find((m) => m.accountId === staffAccount.id)!;
      return {
        ...(changed !== undefined ? { ok: true, changed } : {}),
        operatingDayId: 700,
        dayDate: '2026-12-25',
        timezone: 'Asia/Ho_Chi_Minh',
        serverNow: '2026-12-25T03:05:00Z',
        revision,
        onDutyCount: onDuty.length,
        onDuty,
        members,
        events,
        myStatus: {
          accountId: mine.accountId,
          onDuty: mine.onDuty,
          checkedInAt: mine.checkedInAt,
          checkedInTime: mine.checkedInTime,
          workedMinutesToday: mine.workedMinutesToday,
        },
      };
    };

    const buildCleaningPayload = (changed?: boolean) => ({
      ...(changed !== undefined ? { ok: true, changed } : {}),
      operatingDayId: 700,
      dayDate: '2026-12-25',
      timezone: 'Asia/Ho_Chi_Minh',
      serverNow: '2026-12-25T03:05:00Z',
      revision,
      openTime: '09:00',
      closeTime: '21:00',
      withinOperatingHours: true,
      intervalMinutes: 120,
      checklist,
      status: cleaningState,
      isDue: cleaningState === 'DUE',
      nextDueAt: '2026-12-25T04:00:00Z',
      nextDueTime: cleaningState === 'SNOOZED' ? snoozedUntilTime : '12:30',
      snoozedUntil: cleaningState === 'SNOOZED' ? '2026-12-25T03:25:00Z' : null,
      snoozedUntilTime,
      activeTask:
        cleaningState === 'UPCOMING'
          ? null
          : {
              id: 88,
              status: cleaningState,
              dueAt: '2026-12-25T03:00:00Z',
              dueTime: '10:00',
              snoozedUntil: cleaningState === 'SNOOZED' ? '2026-12-25T03:25:00Z' : null,
              snoozedUntilTime,
              checklist,
            },
      history: cleaningHistory,
    });

    await page.route('**/api/auth/me', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          authenticated: true,
          account: staffAccount,
          studio: {
            id: 30,
            name: 'Favori Studio Q1',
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
          id: 30,
          name: 'Favori Studio Q1',
          defaultOpenTime: '09:00',
          defaultCloseTime: '21:00',
          cleaningIntervalMinutes: 120,
          cleaningChecklist: checklist,
        }),
      }),
    );
    await page.route('**/api/operating-day/today', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          id: 700,
          studioId: 30,
          dayDate: '2026-12-25',
          openTime: '09:00',
          closeTime: '21:00',
          nextTicketNumber: 1,
          revision,
          serverNow: '2026-12-25T03:05:00Z',
          timezone: 'Asia/Ho_Chi_Minh',
        }),
      }),
    );
    await page.route('**/api/rooms', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          rooms: [
            {
              id: 1,
              studioId: 30,
              name: 'Garden Room',
              description: 'Natural light',
              backdropTheme: 'Botanical',
              defaultDurationMinutes: 15,
              active: true,
              displayOrder: 0,
            },
          ],
        }),
      }),
    );
    await page.route('**/api/state**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ options: null, nextGuest: 1, checkedIn: [], activeGuest: null, revision: 0 }),
      }),
    );
    await page.route('**/api/board**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          unchanged: false,
          operatingDay: {
            id: 700,
            studioId: 30,
            dayDate: '2026-12-25',
            openTime: '09:00',
            closeTime: '21:00',
            nextTicketNumber: 1,
            revision: 0,
            serverNow: '2026-12-25T03:05:00Z',
            timezone: 'Asia/Ho_Chi_Minh',
          },
          rooms: [],
          bookings: [],
          sessions: [],
          revision: 0,
          serverNow: '2026-12-25T03:05:00Z',
        }),
      }),
    );
    await page.route('**/api/shifts/today', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(buildShiftsPayload()),
      }),
    );
    await page.route('**/api/shifts', (route) => {
      const body = route.request().postDataJSON() as { action: 'IN' | 'OUT' };
      const mine = members.find((m) => m.accountId === staffAccount.id)!;
      if (body.action === 'IN') {
        mine.onDuty = true;
        mine.checkedInAt = '2026-12-25T02:15:00Z';
        mine.checkedInTime = '09:15';
      } else {
        mine.onDuty = false;
        mine.checkedInAt = null;
        mine.checkedInTime = null;
        mine.workedMinutesToday = 50;
      }
      revision++;
      events.unshift({
        id: nextEventId++,
        accountId: mine.accountId,
        accountName: mine.displayName,
        action: body.action,
        recordedById: mine.accountId,
        recordedByName: mine.displayName,
        recordedAt: body.action === 'IN' ? '2026-12-25T02:15:00Z' : '2026-12-25T03:05:00Z',
        recordedTime: body.action === 'IN' ? '09:15' : '10:05',
      });
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(buildShiftsPayload(true)),
      });
    });
    await page.route('**/api/cleaning/status', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(buildCleaningPayload()),
      }),
    );
    await page.route('**/api/cleaning/snooze', (route) => {
      cleaningState = 'SNOOZED';
      snoozedUntilTime = '10:25';
      revision++;
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(buildCleaningPayload(true)),
      });
    });
    await page.route('**/api/cleaning/complete', (route) => {
      const body = route.request().postDataJSON() as { completedItems?: string[] };
      cleaningState = 'UPCOMING';
      snoozedUntilTime = null;
      revision++;
      cleaningHistory.unshift({
        id: 88,
        status: 'DONE',
        dueAt: '2026-12-25T03:00:00Z',
        dueTime: '10:00',
        completedById: staffAccount.id,
        completedByName: staffAccount.displayName,
        completedAt: '2026-12-25T03:30:00Z',
        completedTime: '10:30',
        checklist: body.completedItems?.length ? body.completedItems : checklist,
      });
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(buildCleaningPayload(true)),
      });
    });

    await page.goto('/');
    await page.getByRole('button', { name: /EN — English/ }).click();

    // Non-blocking shared Cleaning Task header badge & due banner appear without any blocking modal
    await expect(page.getByTestId('cleaning-header-badge')).toBeVisible();
    await expect(page.getByTestId('cleaning-due-banner')).toBeVisible();
    await expect(page.locator('.ant-modal-wrap')).toHaveCount(0);

    // Snooze 20 min from the non-blocking banner
    await page.getByTestId('cleaning-due-banner').getByRole('button', { name: 'Snooze 20 min' }).click();
    await expect(page.getByTestId('cleaning-due-banner')).toHaveCount(0);
    await expect(page.getByTestId('cleaning-header-badge')).toHaveCount(0);

    // Navigate to Shifts & Cleaning
    await page.locator('nav:visible').getByRole('link', { name: 'Shifts & Cleaning' }).click();
    await expect(page.getByRole('heading', { name: 'Shifts & Cleaning' })).toBeVisible();

    // Honest 0-staff state (never fabricated 08:30 / 10:10 times)
    await expect(page.getByTestId('on-duty-count-pill')).toContainText('No staff on duty');
    await expect(page.getByTestId('empty-on-duty-note')).toBeVisible();
    await expect(page.getByText('08:30')).toHaveCount(0);
    await expect(page.getByText('10:10')).toHaveCount(0);

    // Staff does NOT see Admin-only shift assist or Admin cleaning config editor
    await expect(page.getByTestId('admin-assist-shift')).toHaveCount(0);
    await expect(page.getByTestId('cleaning-config-section')).toHaveCount(0);

    // Staff clocks in -> real GMT+7 check-in time derived
    await page.getByTestId('my-shift-card').getByRole('button', { name: 'Clock in' }).click();
    await expect(page.getByTestId('on-duty-count-pill')).toContainText('1 staff on duty');
    await expect(page.getByTestId('on-duty-row-5')).toContainText('Mia Staff');
    await expect(page.getByTestId('on-duty-row-5')).toContainText('09:15 GMT+7');

    // Staff checks checklist item & marks snoozed Cleaning Task done -> logged in cleaning history
    await page.getByLabel('Sweep studio floor').check();
    await page.getByTestId('cleaning-status-box').getByRole('button', { name: 'Mark done' }).click();
    await expect(page.getByTestId('cleaning-history-list')).toContainText('Completed by Mia Staff at 10:30 GMT+7');

    // WCAG 2.1 AA audit on Shifts & Cleaning (Staff view)
    const staffAxe = await new AxeBuilder({ page })
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
      .analyze();
    const staffSerious = staffAxe.violations.filter(
      (v) => v.impact === 'critical' || v.impact === 'serious',
    );
    expect(staffSerious, JSON.stringify(staffSerious, null, 2)).toEqual([]);

    // Staff clocks out -> back to honest 0-staff state
    await page.getByTestId('my-shift-card').getByRole('button', { name: 'Clock out' }).click();
    await expect(page.getByTestId('on-duty-count-pill')).toContainText('No staff on duty');
  });

  test('Owner Admin assists Staff clock-in/out, edits cleaning interval & checklist, completes from banner, and passes WCAG 2.1 AA', async ({
    page,
  }) => {
    const ownerAccount = {
      id: 1,
      studioId: 31,
      loginId: 'owner@studio31.vn',
      displayName: 'Minh Anh',
      role: 'OWNER_ADMIN' as const,
      active: true,
    };

    let revision = 0;
    let nextEventId = 10;
    let intervalMinutes = 120;
    let checklist = ['Sweep studio floor', 'Wipe mirrors & shelves'];
    let cleaningState: 'DUE' | 'UPCOMING' = 'DUE';
    const cleaningHistory: MockCleaningHistory[] = [];
    const events: MockShiftEvent[] = [];
    const members: MockMember[] = [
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
        accountId: 6,
        displayName: 'Nam Staff',
        role: 'STAFF',
        active: true,
        onDuty: false,
        checkedInAt: null,
        checkedInTime: null,
        workedMinutesToday: 0,
      },
    ];

    const buildShiftsPayload = (changed?: boolean) => {
      const onDuty = members
        .filter((m) => m.onDuty)
        .map((m) => ({
          accountId: m.accountId,
          displayName: m.displayName,
          role: m.role,
          checkedInAt: m.checkedInAt,
          checkedInTime: m.checkedInTime,
          recordedById: ownerAccount.id,
          recordedByName: ownerAccount.displayName,
        }));
      const mine = members.find((m) => m.accountId === ownerAccount.id)!;
      return {
        ...(changed !== undefined ? { ok: true, changed } : {}),
        operatingDayId: 701,
        dayDate: '2026-12-25',
        timezone: 'Asia/Ho_Chi_Minh',
        serverNow: '2026-12-25T04:00:00Z',
        revision,
        onDutyCount: onDuty.length,
        onDuty,
        members,
        events,
        myStatus: {
          accountId: mine.accountId,
          onDuty: mine.onDuty,
          checkedInAt: mine.checkedInAt,
          checkedInTime: mine.checkedInTime,
          workedMinutesToday: mine.workedMinutesToday,
        },
      };
    };

    let cleaningEnabled = true;

    const buildCleaningPayload = (changed?: boolean) => ({
      ...(changed !== undefined ? { ok: true, changed } : {}),
      operatingDayId: 701,
      dayDate: '2026-12-25',
      timezone: 'Asia/Ho_Chi_Minh',
      serverNow: '2026-12-25T04:00:00Z',
      revision,
      openTime: '09:00',
      closeTime: '21:00',
      withinOperatingHours: true,
      enabled: cleaningEnabled,
      intervalMinutes,
      checklist,
      status: cleaningEnabled ? cleaningState : 'DISABLED',
      isDue: cleaningEnabled && cleaningState === 'DUE',
      nextDueAt: cleaningEnabled ? '2026-12-25T05:30:00Z' : null,
      nextDueTime: cleaningEnabled ? '12:30' : null,
      snoozedUntil: null,
      snoozedUntilTime: null,
      activeTask:
        cleaningEnabled && cleaningState === 'DUE'
          ? {
              id: 91,
              status: 'DUE',
              dueAt: '2026-12-25T04:00:00Z',
              dueTime: '11:00',
              snoozedUntil: null,
              snoozedUntilTime: null,
              checklist,
            }
          : null,
      history: cleaningHistory,
    });

    await page.route('**/api/auth/me', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          authenticated: true,
          account: ownerAccount,
          studio: {
            id: 31,
            name: 'Favori Studio Q3',
            defaultOpenTime: '09:00',
            defaultCloseTime: '21:00',
          },
        }),
      }),
    );
    await page.route('**/api/studio/settings', (route) => {
      if (route.request().method() === 'PATCH') {
        const body = route.request().postDataJSON() as {
          cleaningEnabled?: boolean;
          cleaningIntervalMinutes?: number;
          cleaningChecklist?: string[];
        };
        if (typeof body.cleaningEnabled === 'boolean') {
          cleaningEnabled = body.cleaningEnabled;
        }
        if (typeof body.cleaningIntervalMinutes === 'number') {
          intervalMinutes = body.cleaningIntervalMinutes;
        }
        if (Array.isArray(body.cleaningChecklist)) {
          checklist = body.cleaningChecklist;
        }
      }
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          id: 31,
          name: 'Favori Studio Q3',
          defaultOpenTime: '09:00',
          defaultCloseTime: '21:00',
          cleaningEnabled,
          cleaningIntervalMinutes: intervalMinutes,
          cleaningChecklist: checklist,
        }),
      });
    });
    await page.route('**/api/operating-day/today', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          id: 701,
          studioId: 31,
          dayDate: '2026-12-25',
          openTime: '09:00',
          closeTime: '21:00',
          nextTicketNumber: 1,
          revision,
          serverNow: '2026-12-25T04:00:00Z',
          timezone: 'Asia/Ho_Chi_Minh',
        }),
      }),
    );
    await page.route('**/api/rooms', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          rooms: [
            {
              id: 2,
              studioId: 31,
              name: 'Retro Room',
              description: 'Warm tones',
              backdropTheme: 'Beige',
              defaultDurationMinutes: 10,
              active: true,
              displayOrder: 0,
            },
          ],
        }),
      }),
    );
    await page.route('**/api/state**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ options: null, nextGuest: 1, checkedIn: [], activeGuest: null, revision: 0 }),
      }),
    );
    await page.route('**/api/board**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          unchanged: false,
          operatingDay: {
            id: 700,
            studioId: 30,
            dayDate: '2026-12-25',
            openTime: '09:00',
            closeTime: '21:00',
            nextTicketNumber: 1,
            revision: 0,
            serverNow: '2026-12-25T03:05:00Z',
            timezone: 'Asia/Ho_Chi_Minh',
          },
          rooms: [],
          bookings: [],
          sessions: [],
          revision: 0,
          serverNow: '2026-12-25T03:05:00Z',
        }),
      }),
    );
    await page.route('**/api/shifts/today', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(buildShiftsPayload()),
      }),
    );
    await page.route('**/api/shifts', (route) => {
      const body = route.request().postDataJSON() as { accountId?: number; action: 'IN' | 'OUT' };
      const targetId = body.accountId ?? ownerAccount.id;
      const member = members.find((m) => m.accountId === targetId)!;
      if (body.action === 'IN') {
        member.onDuty = true;
        member.checkedInAt = '2026-12-25T04:00:00Z';
        member.checkedInTime = '11:00';
      } else {
        member.onDuty = false;
        member.checkedInAt = null;
        member.checkedInTime = null;
      }
      revision++;
      events.unshift({
        id: nextEventId++,
        accountId: member.accountId,
        accountName: member.displayName,
        action: body.action,
        recordedById: ownerAccount.id,
        recordedByName: ownerAccount.displayName,
        recordedAt: '2026-12-25T04:00:00Z',
        recordedTime: '11:00',
      });
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(buildShiftsPayload(true)),
      });
    });
    await page.route('**/api/cleaning/status', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(buildCleaningPayload()),
      }),
    );
    await page.route('**/api/cleaning/complete', (route) => {
      cleaningState = 'UPCOMING';
      revision++;
      cleaningHistory.unshift({
        id: 91,
        status: 'DONE',
        dueAt: '2026-12-25T04:00:00Z',
        dueTime: '11:00',
        completedById: ownerAccount.id,
        completedByName: ownerAccount.displayName,
        completedAt: '2026-12-25T04:02:00Z',
        completedTime: '11:02',
        checklist: [...checklist],
      });
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(buildCleaningPayload(true)),
      });
    });

    await page.goto('/');
    await page.getByRole('button', { name: /EN — English/ }).click();

    // Mark done directly from non-blocking shared due banner on Queue Board
    await expect(page.getByTestId('cleaning-due-banner')).toBeVisible();
    await page.getByTestId('cleaning-due-banner').getByRole('button', { name: 'Mark done' }).click();
    await expect(page.getByTestId('cleaning-due-banner')).toHaveCount(0);

    // Go to Shifts & Cleaning — verify Today's cleaning history lives in its own separate Card
    await page.locator('nav:visible').getByRole('link', { name: 'Shifts & Cleaning' }).click();
    const historyCard = page.getByTestId('cleaning-history-card');
    await expect(historyCard).toBeVisible();
    await expect(historyCard.getByTestId('cleaning-history-list')).toContainText(
      'Completed by Minh Anh at 11:02 GMT+7',
    );

    // Admin toggles cleaning reminders OFF -> interval & checklist hidden, history card still preserved
    await page.getByTestId('cleaning-enabled-switch').click();
    await expect(page.getByTestId('cleaning-disabled-note')).toBeVisible();
    await expect(page.getByLabel('Interval (minutes)')).toHaveCount(0);
    await expect(historyCard.getByTestId('cleaning-history-list')).toContainText(
      'Completed by Minh Anh at 11:02 GMT+7',
    );

    // Toggle cleaning reminders back ON -> interval & checklist reappear
    await page.getByTestId('cleaning-enabled-switch').click();
    await expect(page.getByLabel('Interval (minutes)')).toBeVisible();

    // Admin clocks in Staff member (Nam Staff) on their behalf
    await page.getByLabel('Team member').selectOption('6');
    await page.getByRole('button', { name: 'Clock in member' }).click();
    await expect(page.getByTestId('on-duty-count-pill')).toContainText('1 staff on duty');
    await expect(page.getByTestId('on-duty-row-6')).toContainText('Nam Staff');
    await expect(page.getByTestId('on-duty-row-6')).toContainText('Recorded by Minh Anh');

    // Admin updates cleaning interval & checklist (Add & Remove persist immediately via API)
    await page.getByLabel('Interval (minutes)').fill('90');
    await page.getByLabel('New checklist item').fill('Sanitize studio props');
    await page.getByRole('button', { name: 'Add item' }).click();
    await expect(page.getByRole('checkbox', { name: 'Sanitize studio props' })).toBeVisible();

    await page.getByRole('button', { name: 'Save cleaning settings' }).click();
    await expect(page.getByText('Every 90 min')).toBeVisible();

    // Remove a checklist item directly via X -> persists immediately to API & updates live checklist
    await page.getByRole('button', { name: 'Remove item Wipe mirrors' }).click();
    await expect(page.getByRole('checkbox', { name: 'Wipe mirrors' })).toHaveCount(0);
    await expect(page.getByRole('checkbox', { name: 'Sanitize studio props' })).toBeVisible();

    // Admin clocks out Nam Staff directly from on-duty row
    await page.getByTestId('on-duty-row-6').getByRole('button', { name: 'Clock out' }).click();
    await expect(page.getByTestId('on-duty-count-pill')).toContainText('No staff on duty');

    // WCAG 2.1 AA check on Admin Shifts & Cleaning view
    const adminAxe = await new AxeBuilder({ page })
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
      .analyze();
    const adminSerious = adminAxe.violations.filter(
      (v) => v.impact === 'critical' || v.impact === 'serious',
    );
    expect(adminSerious, JSON.stringify(adminSerious, null, 2)).toEqual([]);

    // Switch to Vietnamese and verify bilingual labels
    await page.getByRole('button', { name: /VI — Tiếng Việt/ }).click();
    await expect(page.getByRole('heading', { name: 'Ca làm & Dọn dẹp' })).toBeVisible();
    await expect(page.getByTestId('on-duty-count-pill')).toContainText('Chưa có nhân viên trong ca');
  });
});
