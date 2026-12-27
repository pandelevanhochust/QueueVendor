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

interface MockTag {
  id: number;
  name: string;
  color: string;
  createdAt: string;
}

interface MockChecklistItem {
  id: string;
  label: string;
  checked: boolean;
}

interface MockTask {
  id: number;
  operatingDayId: number;
  title: string;
  tagId: number | null;
  assignedAccountId: number | null;
  assignedDisplayName: string | null;
  dueTime: string | null;
  reminderEnabled: boolean;
  reminderIntervalMinutes: number | null;
  reminderState: 'OFF' | 'UPCOMING' | 'DUE' | 'SNOOZED' | 'OUTSIDE_HOURS' | 'DONE';
  nextRemindTime: string | null;
  snoozedUntilTime: string | null;
  checklist: MockChecklistItem[];
  status: 'OPEN' | 'DONE';
  createdById: number;
  createdAt: string;
}

interface MockCompletion {
  id: number;
  taskId: number | null;
  taskTitle: string;
  tagName: string | null;
  tagColor: string | null;
  checklist: string[];
  completedById: number;
  completedByName: string;
  completedAt: string;
  completedTime: string;
}

test.describe('Shifts & Studio Tasks (Assignable Checklists & Colored Tags)', () => {
  test('Staff sees targeted due Task banner, snoozes, ticks single todo item, marks done, clocks in/out, and passes WCAG 2.1 AA', async ({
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
    let nextCompletionId = 1;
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

    const tags: MockTag[] = [
      { id: 1, name: 'Cleaning', color: '#2f6b47', createdAt: '2026-12-25T02:00:00Z' },
    ];

    const tasks: MockTask[] = [
      {
        id: 88,
        operatingDayId: 700,
        title: 'Sweep & wipe mirrors',
        tagId: 1,
        assignedAccountId: 5,
        assignedDisplayName: 'Mia Staff',
        dueTime: '18:00',
        reminderEnabled: true,
        reminderIntervalMinutes: 60,
        reminderState: 'DUE',
        nextRemindTime: '10:00',
        snoozedUntilTime: null,
        checklist: [
          { id: 'i-1', label: 'Sweep studio floor', checked: false },
          { id: 'i-2', label: 'Wipe mirrors & shelves', checked: false },
        ],
        status: 'OPEN',
        createdById: 1,
        createdAt: '2026-12-25T02:00:00Z',
      },
    ];

    const history: MockCompletion[] = [];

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

    const serializeTasks = (focusId?: number) => {
      const views = tasks.map((t) => {
        const tag = tags.find((tg) => tg.id === t.tagId) ?? null;
        const isDue = t.reminderState === 'DUE' && t.status === 'OPEN';
        const isDueForMe = isDue && (t.assignedAccountId === staffAccount.id || t.assignedAccountId === null);
        return {
          ...t,
          tagName: tag?.name ?? null,
          tagColor: tag?.color ?? null,
          effectiveDueTime: t.dueTime ?? '21:00',
          isOverdue: false,
          isDue,
          isDueForMe,
          nextRemindAt: t.nextRemindTime ? '2026-12-25T04:30:00Z' : null,
          snoozedUntil: t.snoozedUntilTime ? '2026-12-25T03:25:00Z' : null,
          completedItemsCount: t.checklist.filter((i) => i.checked).length,
          totalItemsCount: t.checklist.length,
          canAct: t.assignedAccountId === null || t.assignedAccountId === staffAccount.id,
        };
      });
      const myDueTasks = views.filter((v) => v.isDueForMe);
      return {
        ok: true,
        changed: true,
        ...(focusId ? { task: views.find((v) => v.id === focusId) } : {}),
        operatingDayId: 700,
        dayDate: '2026-12-25',
        timezone: 'Asia/Ho_Chi_Minh',
        serverNow: '2026-12-25T03:05:00Z',
        revision,
        openTime: '09:00',
        closeTime: '21:00',
        withinOperatingHours: true,
        tags,
        assignableStaff: [{ id: 5, displayName: 'Mia Staff', loginId: 'mia.staff', role: 'STAFF' }],
        tasks: views,
        myDueTasks,
        hasMyDue: myDueTasks.length > 0,
        history,
      };
    };

    await page.route('**/api/auth/me', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          authenticated: true,
          account: staffAccount,
          studio: { id: 30, name: 'Favori Studio Q1', defaultOpenTime: '09:00', defaultCloseTime: '21:00' },
        }),
      }),
    );
    await page.route('**/api/studio/settings', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ id: 30, name: 'Favori Studio Q1', defaultOpenTime: '09:00', defaultCloseTime: '21:00' }),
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
      route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(buildShiftsPayload()) }),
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

    await page.route('**/api/task**', (route) => {
      const req = route.request();
      const pathname = new URL(req.url()).pathname;
      if (pathname.endsWith('/snooze')) {
        const t = tasks[0];
        t.reminderState = 'SNOOZED';
        t.snoozedUntilTime = '10:25';
        revision++;
        return route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify(serializeTasks(t.id)),
        });
      }
      if (pathname.endsWith('/complete')) {
        const t = tasks[0];
        const tag = tags.find((tg) => tg.id === t.tagId) ?? null;
        const checkedLabels = t.checklist.filter((i) => i.checked).map((i) => i.label);
        history.unshift({
          id: nextCompletionId++,
          taskId: t.id,
          taskTitle: t.title,
          tagName: tag?.name ?? null,
          tagColor: tag?.color ?? null,
          checklist: checkedLabels.length ? checkedLabels : t.checklist.map((i) => i.label),
          completedById: staffAccount.id,
          completedByName: staffAccount.displayName,
          completedAt: '2026-12-25T03:30:00Z',
          completedTime: '10:30',
        });
        t.checklist.forEach((i) => {
          i.checked = false;
        });
        t.reminderState = 'UPCOMING';
        t.snoozedUntilTime = null;
        t.nextRemindTime = '11:30';
        revision++;
        return route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify(serializeTasks(t.id)),
        });
      }
      const itemMatch = pathname.match(/^\/api\/task\/\d+\/items\/([^/]+)$/);
      if (itemMatch) {
        const itemId = decodeURIComponent(itemMatch[1]);
        const body = req.postDataJSON() as { checked?: boolean };
        const item = tasks[0].checklist.find((i) => i.id === itemId)!;
        item.checked = body.checked ?? !item.checked;
        revision++;
        return route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify(serializeTasks(tasks[0].id)),
        });
      }
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(serializeTasks()),
      });
    });

    await page.goto('/');
    await page.getByRole('button', { name: /EN — English/ }).click();

    // Non-blocking targeted Task header badge & due banner appear for assigned Staff
    await expect(page.getByTestId('task-header-badge')).toBeVisible();
    await expect(page.getByTestId('task-due-banner')).toBeVisible();
    await expect(page.getByTestId('task-due-banner')).toContainText('Sweep & wipe mirrors');
    await expect(page.getByTestId('task-due-banner')).toContainText('Cleaning');

    // Snooze 20 min from the banner -> clears banner & badge immediately
    await page.getByTestId('task-due-banner').getByRole('button', { name: 'Snooze 20 min' }).click();
    await expect(page.getByTestId('task-due-banner')).toHaveCount(0);
    await expect(page.getByTestId('task-header-badge')).toHaveCount(0);

    // Navigate to Shifts & Tasks
    await page.locator('nav:visible').getByRole('link', { name: 'Shifts & Tasks' }).click();
    await expect(page.getByRole('heading', { name: 'Shifts & Tasks' })).toBeVisible();

    // Honest 0-staff state; Staff does NOT see Admin-only Create Task or Manage Tags buttons
    await expect(page.getByTestId('on-duty-count-pill')).toContainText('No staff on duty');
    await expect(page.getByTestId('new-task-btn')).toHaveCount(0);
    await expect(page.getByTestId('manage-tags-btn')).toHaveCount(0);

    // Staff clocks in -> real GMT+7 time derived
    await page.getByTestId('my-shift-card').getByRole('button', { name: 'Clock in' }).click();
    await expect(page.getByTestId('on-duty-count-pill')).toContainText('1 staff on duty');

    // Staff ticks single checklist item like a todo list -> persisted & progress updates
    const taskCard = page.getByTestId('task-card-88');
    await taskCard.getByLabel('Sweep studio floor').check();
    await expect(taskCard).toContainText('1 / 2 checked');

    // Staff clicks Mark done -> logs into separate Today's Task History card & resets ticks for next cycle
    await page.getByTestId('task-mark-done-88').click();
    await expect(page.getByTestId('task-history-card')).toBeVisible();
    await expect(page.getByTestId('task-history-list')).toContainText('Sweep & wipe mirrors');
    await expect(page.getByTestId('task-history-list')).toContainText('Completed by Mia Staff at 10:30 GMT+7');
    await expect(taskCard.getByLabel('Sweep studio floor')).not.toBeChecked();

    // WCAG 2.1 AA audit on Shifts & Tasks (Staff view)
    const staffAxe = await new AxeBuilder({ page })
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
      .analyze();
    const staffSerious = staffAxe.violations.filter(
      (v) => v.impact === 'critical' || v.impact === 'serious',
    );
    expect(staffSerious, JSON.stringify(staffSerious, null, 2)).toEqual([]);

    // Staff clocks out
    await page.getByTestId('my-shift-card').getByRole('button', { name: 'Clock out' }).click();
    await expect(page.getByTestId('on-duty-count-pill')).toContainText('No staff on duty');
  });

  test('Owner Admin manages colored Tags (including deleting Cleaning), creates & assigns Task, toggles Reminder (None/30m/60m/2h/4h), edits checklist inline, and passes WCAG 2.1 AA', async ({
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
    let nextTagId = 2;
    let nextTaskId = 100;
    let nextItemNum = 10;
    let nextCompletionId = 1;

    const tags: MockTag[] = [
      { id: 1, name: 'Cleaning', color: '#2f6b47', createdAt: '2026-12-25T02:00:00Z' },
    ];
    const tasks: MockTask[] = [];
    const history: MockCompletion[] = [];
    const assignableStaff = [{ id: 6, displayName: 'Nam Staff', loginId: 'nam.staff', role: 'STAFF' }];

    const serializeTasks = (focusId?: number) => {
      const views = tasks.map((t) => {
        const tag = tags.find((tg) => tg.id === t.tagId) ?? null;
        return {
          ...t,
          tagName: tag?.name ?? null,
          tagColor: tag?.color ?? null,
          effectiveDueTime: t.dueTime ?? '21:00',
          isOverdue: false,
          isDue: t.reminderState === 'DUE' && t.status === 'OPEN',
          isDueForMe: false,
          nextRemindAt: t.nextRemindTime ? '2026-12-25T06:00:00Z' : null,
          snoozedUntil: null,
          completedItemsCount: t.checklist.filter((i) => i.checked).length,
          totalItemsCount: t.checklist.length,
          canAct: true,
        };
      });
      return {
        ok: true,
        changed: true,
        ...(focusId ? { task: views.find((v) => v.id === focusId) } : {}),
        operatingDayId: 701,
        dayDate: '2026-12-25',
        timezone: 'Asia/Ho_Chi_Minh',
        serverNow: '2026-12-25T04:00:00Z',
        revision,
        openTime: '09:00',
        closeTime: '21:00',
        withinOperatingHours: true,
        tags,
        assignableStaff,
        tasks: views,
        myDueTasks: [],
        hasMyDue: false,
        history,
      };
    };

    await page.route('**/api/auth/me', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          authenticated: true,
          account: ownerAccount,
          studio: { id: 31, name: 'Favori Studio Q3', defaultOpenTime: '09:00', defaultCloseTime: '21:00' },
        }),
      }),
    );
    await page.route('**/api/studio/settings', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ id: 31, name: 'Favori Studio Q3', defaultOpenTime: '09:00', defaultCloseTime: '21:00' }),
      }),
    );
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
      route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ rooms: [] }) }),
    );
    await page.route('**/api/board**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          unchanged: false,
          operatingDay: {
            id: 701,
            studioId: 31,
            dayDate: '2026-12-25',
            openTime: '09:00',
            closeTime: '21:00',
            nextTicketNumber: 1,
            revision: 0,
            serverNow: '2026-12-25T04:00:00Z',
            timezone: 'Asia/Ho_Chi_Minh',
          },
          rooms: [],
          bookings: [],
          sessions: [],
          revision: 0,
          serverNow: '2026-12-25T04:00:00Z',
        }),
      }),
    );
    await page.route('**/api/shifts/today', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          operatingDayId: 701,
          dayDate: '2026-12-25',
          timezone: 'Asia/Ho_Chi_Minh',
          serverNow: '2026-12-25T04:00:00Z',
          revision: 0,
          onDutyCount: 0,
          onDuty: [],
          members: [
            { accountId: 1, displayName: 'Minh Anh', role: 'OWNER_ADMIN', active: true, onDuty: false, checkedInAt: null, checkedInTime: null, workedMinutesToday: 0 },
            { accountId: 6, displayName: 'Nam Staff', role: 'STAFF', active: true, onDuty: false, checkedInAt: null, checkedInTime: null, workedMinutesToday: 0 },
          ],
          events: [],
          myStatus: { accountId: 1, onDuty: false, checkedInAt: null, checkedInTime: null, workedMinutesToday: 0 },
        }),
      }),
    );

    // Single path-based dispatcher for /api/task and /api/task/tags (avoids Playwright LIFO glob collisions)
    await page.route('**/api/task**', (route) => {
      const req = route.request();
      const method = req.method();
      const pathname = new URL(req.url()).pathname;

      // /api/task/tags/{id}
      const tagIdMatch = pathname.match(/^\/api\/task\/tags\/(\d+)$/);
      if (tagIdMatch) {
        const id = Number(tagIdMatch[1]);
        if (method === 'DELETE') {
          const idx = tags.findIndex((tg) => tg.id === id);
          if (idx >= 0) tags.splice(idx, 1);
          tasks.forEach((t) => {
            if (t.tagId === id) t.tagId = null;
          });
          return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ ok: true }) });
        }
      }

      // /api/task/tags
      if (pathname === '/api/task/tags') {
        if (method === 'POST') {
          const body = req.postDataJSON() as { name: string; color: string };
          const created: MockTag = {
            id: nextTagId++,
            name: body.name.trim(),
            color: body.color || '#8b5e34',
            createdAt: '2026-12-25T04:00:00Z',
          };
          tags.push(created);
          return route.fulfill({ status: 201, contentType: 'application/json', body: JSON.stringify(created) });
        }
        return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ tags }) });
      }

      // /api/task/{taskId}/items/{itemId}
      const itemMatch = pathname.match(/^\/api\/task\/(\d+)\/items\/([^/]+)$/);
      if (itemMatch) {
        const taskId = Number(itemMatch[1]);
        const itemId = decodeURIComponent(itemMatch[2]);
        const task = tasks.find((t) => t.id === taskId)!;
        if (method === 'DELETE') {
          task.checklist = task.checklist.filter((i) => i.id !== itemId);
        } else if (method === 'PATCH') {
          const body = req.postDataJSON() as { checked?: boolean };
          const item = task.checklist.find((i) => i.id === itemId)!;
          item.checked = body.checked ?? !item.checked;
        }
        revision++;
        return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(serializeTasks(taskId)) });
      }

      // /api/task/{taskId}/items
      const addItemMatch = pathname.match(/^\/api\/task\/(\d+)\/items$/);
      if (addItemMatch && method === 'POST') {
        const taskId = Number(addItemMatch[1]);
        const body = req.postDataJSON() as { label: string };
        const task = tasks.find((t) => t.id === taskId)!;
        task.checklist.push({ id: `i-${nextItemNum++}`, label: body.label.trim(), checked: false });
        revision++;
        return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(serializeTasks(taskId)) });
      }

      // /api/task/{taskId}/complete
      const completeMatch = pathname.match(/^\/api\/task\/(\d+)\/complete$/);
      if (completeMatch && method === 'POST') {
        const taskId = Number(completeMatch[1]);
        const task = tasks.find((t) => t.id === taskId)!;
        const tag = tags.find((tg) => tg.id === task.tagId) ?? null;
        history.unshift({
          id: nextCompletionId++,
          taskId: task.id,
          taskTitle: task.title,
          tagName: tag?.name ?? null,
          tagColor: tag?.color ?? null,
          checklist: task.checklist.map((i) => i.label),
          completedById: ownerAccount.id,
          completedByName: ownerAccount.displayName,
          completedAt: '2026-12-25T04:10:00Z',
          completedTime: '11:10',
        });
        if (!task.reminderEnabled || task.reminderIntervalMinutes === null) {
          task.status = 'DONE';
          task.reminderState = 'DONE';
          task.checklist.forEach((i) => {
            i.checked = true;
          });
        }
        revision++;
        return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(serializeTasks(taskId)) });
      }

      // /api/task/{taskId}
      const taskMatch = pathname.match(/^\/api\/task\/(\d+)$/);
      if (taskMatch && method === 'PATCH') {
        const taskId = Number(taskMatch[1]);
        const body = req.postDataJSON() as {
          reminderEnabled?: boolean;
          reminderIntervalMinutes?: number | null;
        };
        const task = tasks.find((t) => t.id === taskId)!;
        if (typeof body.reminderEnabled === 'boolean') task.reminderEnabled = body.reminderEnabled;
        if ('reminderIntervalMinutes' in body) task.reminderIntervalMinutes = body.reminderIntervalMinutes ?? null;
        if (task.reminderEnabled && task.reminderIntervalMinutes != null) {
          task.reminderState = 'UPCOMING';
          task.nextRemindTime = task.reminderIntervalMinutes === 120 ? '13:00' : '12:00';
        } else {
          task.reminderState = 'OFF';
          task.nextRemindTime = null;
        }
        revision++;
        return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(serializeTasks(taskId)) });
      }

      // /api/task
      if (pathname === '/api/task' && method === 'POST') {
        const body = req.postDataJSON() as {
          title: string;
          tagId: number | null;
          assignedAccountId: number | null;
          dueTime: string | null;
          reminderEnabled: boolean;
          reminderIntervalMinutes: number | null;
          checklist: string[];
        };
        const staff = assignableStaff.find((s) => s.id === body.assignedAccountId) ?? null;
        const created: MockTask = {
          id: nextTaskId++,
          operatingDayId: 701,
          title: body.title.trim(),
          tagId: body.tagId,
          assignedAccountId: body.assignedAccountId,
          assignedDisplayName: staff?.displayName ?? null,
          dueTime: body.dueTime,
          reminderEnabled: body.reminderEnabled,
          reminderIntervalMinutes: body.reminderIntervalMinutes,
          reminderState: body.reminderEnabled && body.reminderIntervalMinutes != null ? 'UPCOMING' : 'OFF',
          nextRemindTime: body.reminderEnabled && body.reminderIntervalMinutes != null ? '12:00' : null,
          snoozedUntilTime: null,
          checklist: (body.checklist ?? []).map((label) => ({
            id: `i-${nextItemNum++}`,
            label,
            checked: false,
          })),
          status: 'OPEN',
          createdById: ownerAccount.id,
          createdAt: '2026-12-25T04:00:00Z',
        };
        tasks.push(created);
        revision++;
        return route.fulfill({
          status: 201,
          contentType: 'application/json',
          body: JSON.stringify(serializeTasks(created.id)),
        });
      }

      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(serializeTasks()) });
    });

    await page.goto('/shifts');
    await page.getByRole('button', { name: /EN — English/ }).click();
    await expect(page.getByRole('heading', { name: 'Shifts & Tasks' })).toBeVisible();

    // Default colored "Cleaning" tag appears in the tag filter bar
    await expect(page.getByTestId('task-tag-filter-bar')).toContainText('Cleaning');

    // Open Manage Tags modal -> add custom colored tag "Props" & delete default "Cleaning" tag
    await page.getByTestId('manage-tags-btn').click();
    const tagsDialog = page.getByRole('dialog');
    await expect(tagsDialog.getByTestId('tags-modal-list')).toContainText('Cleaning');
    await tagsDialog.getByLabel('Tag name').fill('Props');
    await tagsDialog.getByRole('button', { name: '#8b5e34' }).click();
    await tagsDialog.getByRole('button', { name: 'Add tag' }).click();
    await expect(tagsDialog.getByTestId('tags-modal-list')).toContainText('Props');

    await tagsDialog.getByRole('button', { name: 'Delete tag Cleaning' }).click();
    await expect(tagsDialog.getByTestId('tags-modal-list')).not.toContainText('Cleaning');
    await tagsDialog.getByRole('button', { name: 'Close' }).click();

    // Open + New Task modal -> create a Task with tag "Props", assigned to Nam Staff, Reminder OFF
    await page.getByTestId('new-task-btn').click();
    const taskDialog = page.getByRole('dialog');
    await taskDialog.getByLabel('Task title').fill('Reset tripod & props');
    await taskDialog.getByLabel('Tag (optional, 1 per task)').selectOption('2');
    await taskDialog.getByLabel('Assign to Staff').selectOption('6');
    await taskDialog.getByPlaceholder('e.g. Wipe mirrors & lens glass').fill('Check strobe batteries');
    await taskDialog.getByRole('button', { name: '+ Add' }).click();
    await taskDialog.getByRole('button', { name: 'Create task' }).click();

    const taskCard = page.getByTestId('task-card-100');
    await expect(taskCard).toBeVisible();
    await expect(taskCard).toContainText('Props');
    await expect(taskCard).toContainText('Assigned to Nam Staff');
    await expect(taskCard).toContainText('No auto-remind');

    // Add & remove checklist items directly inline inside the unified card
    await taskCard.getByPlaceholder('Add a checklist item…').fill('Organize sunglasses');
    await taskCard.getByRole('button', { name: '+ Add' }).click();
    await expect(taskCard.getByRole('checkbox', { name: 'Organize sunglasses' })).toBeVisible();
    await taskCard.getByRole('button', { name: 'Remove item Organize sunglasses' }).click();
    await expect(taskCard.getByRole('checkbox', { name: 'Organize sunglasses' })).toHaveCount(0);

    // Toggle Reminder ON -> interval dropdown pops up with None / 30m / 60m / 2h / 4h
    await page.getByTestId('task-reminder-switch-100').click();
    const intervalSelect = page.getByTestId('task-interval-select-100');
    await expect(intervalSelect).toBeVisible();
    await expect(intervalSelect.locator('option[value="120"]')).toHaveText('2h');
    await expect(intervalSelect.locator('option[value="240"]')).toHaveText('4h');
    await intervalSelect.selectOption('120');
    await expect(taskCard).toContainText('Next reminder at 13:00 GMT+7');

    // Toggle Reminder back OFF and mark done -> completes for the day & logs into separate History card
    await page.getByTestId('task-reminder-switch-100').click();
    await expect(taskCard).toContainText('No auto-remind');
    await page.getByTestId('task-mark-done-100').click();
    await expect(taskCard).toContainText('Done for today');
    await expect(page.getByTestId('task-history-list')).toContainText('Reset tripod & props');
    await expect(page.getByTestId('task-history-list')).toContainText('Props');

    // WCAG 2.1 AA check on Admin Shifts & Tasks view
    const adminAxe = await new AxeBuilder({ page })
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
      .analyze();
    const adminSerious = adminAxe.violations.filter(
      (v) => v.impact === 'critical' || v.impact === 'serious',
    );
    expect(adminSerious, JSON.stringify(adminSerious, null, 2)).toEqual([]);

    // Switch to Vietnamese and verify bilingual labels
    await page.getByRole('button', { name: /VI — Tiếng Việt/ }).click();
    await expect(page.getByRole('heading', { name: 'Ca làm & Công việc' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Công việc Studio' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Lịch sử công việc hôm nay' })).toBeVisible();
  });
});
