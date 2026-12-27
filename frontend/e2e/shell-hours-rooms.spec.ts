import { test, expect } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';

interface MockRoom {
  id: number;
  studioId: number;
  name: string;
  description: string;
  backdropTheme: string;
  defaultDurationMinutes: number;
  active: boolean;
  displayOrder: number;
}

test.describe('Ticket 03: 4-Section Responsive Shell, Operating Hours, Flat Rooms & Quick Setup', () => {
  test('Fresh Studio sees clean 3-step Quick Setup (no fake demo data), completes setup, and passes WCAG 2.1 AA', async ({
    page,
  }) => {
    const studio = {
      id: 20,
      name: 'Favori Fresh Studio',
      defaultOpenTime: '09:00',
      defaultCloseTime: '21:00',
      cleaningIntervalMinutes: 120,
    };
    const rooms: MockRoom[] = [];
    let nextRoomId = 101;
    let dayRevision = 0;

    await page.route('**/api/auth/me', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          authenticated: true,
          account: {
            id: 1,
            studioId: 20,
            loginId: 'owner@fresh.vn',
            displayName: 'Minh Anh',
            role: 'OWNER_ADMIN',
            active: true,
          },
          studio: {
            id: studio.id,
            name: studio.name,
            defaultOpenTime: studio.defaultOpenTime,
            defaultCloseTime: studio.defaultCloseTime,
          },
        }),
      }),
    );

    await page.route('**/api/studio/settings', async (route) => {
      if (route.request().method() === 'PATCH') {
        const body = route.request().postDataJSON() as Partial<typeof studio>;
        if (body.name) studio.name = body.name;
        if (body.defaultOpenTime) studio.defaultOpenTime = body.defaultOpenTime;
        if (body.defaultCloseTime) studio.defaultCloseTime = body.defaultCloseTime;
        dayRevision++;
      }
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(studio),
      });
    });

    await page.route('**/api/operating-day/today', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          id: 500,
          studioId: 20,
          dayDate: '2026-12-25',
          openTime: studio.defaultOpenTime,
          closeTime: studio.defaultCloseTime,
          nextTicketNumber: 1,
          revision: dayRevision,
          serverNow: '2026-12-25T03:00:00Z',
          timezone: 'Asia/Ho_Chi_Minh',
        }),
      }),
    );

    await page.route('**/api/rooms', async (route) => {
      if (route.request().method() === 'POST') {
        const body = route.request().postDataJSON() as {
          name: string;
          description?: string;
          backdropTheme?: string;
          defaultDurationMinutes?: number;
        };
        const created: MockRoom = {
          id: nextRoomId++,
          studioId: 20,
          name: body.name,
          description: body.description ?? '',
          backdropTheme: body.backdropTheme ?? '',
          defaultDurationMinutes: body.defaultDurationMinutes ?? 10,
          active: true,
          displayOrder: rooms.length,
        };
        rooms.push(created);
        return route.fulfill({
          status: 201,
          contentType: 'application/json',
          body: JSON.stringify(created),
        });
      }
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ rooms }),
      });
    });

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
            id: 500,
            studioId: 20,
            dayDate: '2026-12-25',
            openTime: studio.defaultOpenTime,
            closeTime: studio.defaultCloseTime,
            nextTicketNumber: 1,
            revision: dayRevision,
            serverNow: '2026-12-25T03:00:00Z',
            timezone: 'Asia/Ho_Chi_Minh',
          },
          rooms: rooms.filter((r) => r.active),
          bookings: [],
          sessions: [],
          revision: dayRevision,
          serverNow: '2026-12-25T03:00:00Z',
        }),
      }),
    );
    await page.route('**/api/task**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ tags: [], assignableStaff: [], tasks: [], myDueTasks: [], hasMyDue: false, history: [] }),
      }),
    );

    await page.goto('/');
    await page.getByRole('button', { name: /EN — English/ }).click();

    // No fake demo data seeded
    await expect(page.getByText('Mia Lê')).toHaveCount(0);
    await expect(page.getByText('#13')).toHaveCount(0);
    await expect(page.getByText('Hôm nay⌄')).toHaveCount(0);

    // Quick Setup card visible for fresh 0-room studio
    await expect(page.getByRole('heading', { name: 'Studio Quick Setup' })).toBeVisible();

    // WCAG 2.1 AA check on Quick Setup
    const setupAxe = await new AxeBuilder({ page })
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
      .analyze();
    const setupSerious = setupAxe.violations.filter(
      (v) => v.impact === 'critical' || v.impact === 'serious',
    );
    expect(setupSerious, JSON.stringify(setupSerious, null, 2)).toEqual([]);

    // Step 1: Operating Hours
    await page.getByLabel('Opening time (GMT+7)').fill('08:30');
    await page.getByLabel('Closing time (GMT+7)').fill('22:00');
    await page.getByRole('button', { name: 'Save & continue' }).click();

    // Step 2: Add first Room
    await page.getByLabel('Room name').fill('Garden Room');
    await page.getByLabel('Description').fill('Natural window light');
    await page.getByLabel('Backdrop / theme').fill('Botanical Green');
    await page.getByLabel('Default duration (minutes)').selectOption('15');
    await page.getByRole('button', { name: 'Add Room', exact: true }).click();

    await expect(page.getByText('Garden Room', { exact: true })).toBeVisible();
    await page.getByRole('button', { name: 'Continue to Team' }).click();

    // Step 3: Skip optional team member and finish
    await page.getByRole('button', { name: 'Finish setup' }).click();

    // Queue Board now renders real flat Room + updated Operating Hours
    await expect(page.getByRole('heading', { name: 'Queue Board' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Garden Room' })).toBeVisible();
    await expect(page.getByText('Botanical Green')).toBeVisible();
    await expect(page.getByText('Operating Hours: 08:30–22:00 GMT+7')).toBeVisible();
  });

  test('Studio Admin manages Rooms (create, edit, archive conflict, archive, restore, delete) & Operating Hours with WCAG 2.1 AA', async ({
    page,
  }) => {
    const studio = {
      id: 21,
      name: 'Favori Studio Q1',
      defaultOpenTime: '09:00',
      defaultCloseTime: '21:00',
      cleaningIntervalMinutes: 120,
    };
    const rooms: MockRoom[] = [
      {
        id: 1,
        studioId: 21,
        name: 'Garden Room',
        description: 'Bright plants corner',
        backdropTheme: 'Botanical',
        defaultDurationMinutes: 15,
        active: true,
        displayOrder: 0,
      },
    ];
    let nextRoomId = 2;
    let blockArchiveForId: number | null = 1;

    await page.route('**/api/auth/me', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          authenticated: true,
          account: {
            id: 1,
            studioId: 21,
            loginId: 'owner@q1.vn',
            displayName: 'Minh Anh',
            role: 'OWNER_ADMIN',
            active: true,
          },
          studio,
        }),
      }),
    );
    await page.route('**/api/studio/settings', (route) =>
      route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(studio) }),
    );
    await page.route('**/api/operating-day/today', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          id: 501,
          studioId: 21,
          dayDate: '2026-12-25',
          openTime: studio.defaultOpenTime,
          closeTime: studio.defaultCloseTime,
          nextTicketNumber: 1,
          revision: 0,
          serverNow: '2026-12-25T03:00:00Z',
          timezone: 'Asia/Ho_Chi_Minh',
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
            id: 501,
            studioId: 21,
            dayDate: '2026-12-25',
            openTime: studio.defaultOpenTime,
            closeTime: studio.defaultCloseTime,
            nextTicketNumber: 1,
            revision: 0,
            serverNow: '2026-12-25T03:00:00Z',
            timezone: 'Asia/Ho_Chi_Minh',
          },
          rooms: rooms.filter((r) => r.active),
          bookings: [],
          sessions: [],
          revision: 0,
          serverNow: '2026-12-25T03:00:00Z',
        }),
      }),
    );
    await page.route('**/api/rooms', async (route) => {
      if (route.request().method() === 'POST') {
        const body = route.request().postDataJSON() as Partial<MockRoom>;
        const created: MockRoom = {
          id: nextRoomId++,
          studioId: 21,
          name: body.name ?? 'New Room',
          description: body.description ?? '',
          backdropTheme: body.backdropTheme ?? '',
          defaultDurationMinutes: body.defaultDurationMinutes ?? 10,
          active: true,
          displayOrder: rooms.length,
        };
        rooms.push(created);
        return route.fulfill({ status: 201, contentType: 'application/json', body: JSON.stringify(created) });
      }
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ rooms }) });
    });
    await page.route('**/api/rooms/*/archive', (route) => {
      const id = Number(route.request().url().split('/').slice(-2)[0]);
      if (blockArchiveForId === id) {
        return route.fulfill({
          status: 409,
          contentType: 'application/json',
          body: JSON.stringify({
            code: 'ROOM_HAS_ACTIVE_SESSIONS',
            params: {},
            message: 'Room has active sessions',
          }),
        });
      }
      const room = rooms.find((r) => r.id === id);
      if (room) room.active = false;
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(room) });
    });
    await page.route('**/api/rooms/*/restore', (route) => {
      const id = Number(route.request().url().split('/').slice(-2)[0]);
      const room = rooms.find((r) => r.id === id);
      if (room) room.active = true;
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(room) });
    });
    await page.route('**/api/rooms/*', async (route) => {
      const id = Number(route.request().url().split('/').pop());
      if (route.request().method() === 'DELETE') {
        const idx = rooms.findIndex((r) => r.id === id);
        if (idx >= 0) rooms.splice(idx, 1);
        return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ ok: true }) });
      }
      if (route.request().method() === 'PATCH') {
        const body = route.request().postDataJSON() as Partial<MockRoom>;
        const room = rooms.find((r) => r.id === id);
        if (room) Object.assign(room, body);
        return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(room) });
      }
      return route.continue();
    });
    await page.route('**/api/task**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ tags: [], assignableStaff: [], tasks: [], myDueTasks: [], hasMyDue: false, history: [] }),
      }),
    );

    await page.goto('/');
    await page.getByRole('button', { name: /EN — English/ }).click();

    // Navigate to Studio Admin via the visible navigation (sidebar on desktop, bottom bar on mobile)
    await page.locator('nav:visible').getByRole('link', { name: 'Studio Admin' }).click();
    await expect(page.getByRole('heading', { name: 'Studio Admin' })).toBeVisible();

    // Add a second Room via top-right Add Room button -> Modal
    await page.getByTestId('open-add-room-modal-btn').click();
    const addDialog = page.getByRole('dialog');
    await expect(addDialog).toBeVisible();
    await addDialog.getByLabel('Room name').fill('Retro Room');
    await addDialog.getByLabel('Backdrop / theme').fill('Warm Beige');
    await addDialog.getByLabel('Default duration (minutes)').selectOption('20');
    await addDialog.getByRole('button', { name: 'Add Room', exact: true }).click();
    await expect(addDialog).toBeHidden();
    const retroRow = page.getByTestId('room-row-2');
    await expect(retroRow.getByText('Retro Room', { exact: true })).toBeVisible();

    // Try archiving Garden Room while active sessions exist -> shows translated 409 conflict alert
    const gardenRow = page.getByTestId('room-row-1');
    await gardenRow.getByRole('button', { name: 'Archive' }).click();
    await page.getByRole('button', { name: 'Confirm' }).click();
    await expect(page.locator('.inline-alert[role="alert"]')).toContainText(
      'cannot be archived while it has active Sessions',
    );

    // Clear active session conflict -> archive succeeds, then restore succeeds
    blockArchiveForId = null;
    await gardenRow.getByRole('button', { name: 'Archive' }).click();
    await page.getByRole('button', { name: 'Confirm' }).click();
    await expect(gardenRow.getByText('Archived')).toBeVisible();

    await gardenRow.getByRole('button', { name: 'Restore' }).click();
    await expect(gardenRow.getByText('Active')).toBeVisible();

    // Delete Retro Room with confirmation
    await retroRow.getByRole('button', { name: 'Delete' }).click();
    await page.getByRole('button', { name: 'Confirm' }).click();
    await expect(retroRow).toHaveCount(0);

    // WCAG 2.1 AA check on Studio Admin -> Rooms & Hours
    const adminAxe = await new AxeBuilder({ page })
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
      .analyze();
    const adminSerious = adminAxe.violations.filter(
      (v) => v.impact === 'critical' || v.impact === 'serious',
    );
    expect(adminSerious, JSON.stringify(adminSerious, null, 2)).toEqual([]);
  });

  test('Staff role exposes only Guest Screen Preview inside Studio Admin and mobile viewport renders >=44px bottom tab bar passing WCAG 2.1 AA', async ({
    page,
    viewport,
  }) => {
    await page.route('**/api/auth/me', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          authenticated: true,
          account: {
            id: 5,
            studioId: 21,
            loginId: 'mia.staff',
            displayName: 'Mia Staff',
            role: 'STAFF',
            active: true,
          },
          studio: {
            id: 21,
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
          id: 21,
          name: 'Favori Studio Q1',
          defaultOpenTime: '09:00',
          defaultCloseTime: '21:00',
          cleaningIntervalMinutes: 120,
        }),
      }),
    );
    await page.route('**/api/operating-day/today', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          id: 502,
          studioId: 21,
          dayDate: '2026-12-25',
          openTime: '09:00',
          closeTime: '21:00',
          nextTicketNumber: 1,
          revision: 0,
          serverNow: '2026-12-25T03:00:00Z',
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
              studioId: 21,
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
            id: 502,
            studioId: 21,
            dayDate: '2026-12-25',
            openTime: '09:00',
            closeTime: '21:00',
            nextTicketNumber: 1,
            revision: 0,
            serverNow: '2026-12-25T03:00:00Z',
            timezone: 'Asia/Ho_Chi_Minh',
          },
          rooms: [
            {
              id: 1,
              studioId: 21,
              name: 'Garden Room',
              description: 'Natural light',
              backdropTheme: 'Botanical',
              defaultDurationMinutes: 10,
              active: true,
              displayOrder: 0,
            },
          ],
          bookings: [],
          sessions: [],
          revision: 0,
          serverNow: '2026-12-25T03:00:00Z',
        }),
      }),
    );
    await page.route('**/api/task**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          tags: [],
          assignableStaff: [],
          tasks: [],
          myDueTasks: [],
          hasMyDue: false,
          history: [],
        }),
      }),
    );
    await page.route('**/api/shifts/today', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          dayDate: '2026-12-25',
          serverNow: '2026-12-25T03:00:00Z',
          timezone: 'Asia/Ho_Chi_Minh',
          onDutyCount: 0,
          onDuty: [],
          team: [],
          events: [],
        }),
      }),
    );
    await page.route('**/api/guests**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          from: '2026-12-25',
          to: '2026-12-25',
          today: '2026-12-25',
          restrictedToToday: true,
          guests: [],
        }),
      }),
    );

    await page.goto('/');
    await page.getByRole('button', { name: /EN — English/ }).click();

    const visibleNav = page.locator('nav:visible');
    await expect(visibleNav.getByRole('link', { name: 'Queue Board' })).toBeVisible();
    await expect(visibleNav.getByRole('link', { name: 'Shifts & Tasks' })).toBeVisible();
    await expect(visibleNav.getByRole('link', { name: 'Guests & Feedback' })).toBeVisible();
    await expect(visibleNav.getByRole('link', { name: 'Studio Admin' })).toBeVisible();

    // Check touch targets on visible navigation links (>= 44px height & width)
    const navLinks = visibleNav.getByRole('link');
    const count = await navLinks.count();
    expect(count).toBe(4);
    for (let i = 0; i < count; i++) {
      const box = await navLinks.nth(i).boundingBox();
      expect(box?.height ?? 0).toBeGreaterThanOrEqual(44);
      expect(box?.width ?? 0).toBeGreaterThanOrEqual(44);
    }

    if ((viewport?.width ?? 1280) < 768) {
      // Mobile bottom tab bar visible, desktop sidebar hidden
      await expect(page.locator('.mobile-bottom-nav')).toBeVisible();
      await expect(page.locator('.shell-sidebar')).toBeHidden();
    } else {
      await expect(page.locator('.shell-sidebar')).toBeVisible();
      await expect(page.locator('.mobile-bottom-nav')).toBeHidden();
    }

    // Role-gated: Staff opening Studio Admin routes to /admin/guest-preview and sees ONLY Guest Screen Preview tab
    await visibleNav.getByRole('link', { name: 'Studio Admin' }).click();
    await expect(page).toHaveURL(/\/admin\/guest-preview$/);
    await expect(page.getByRole('tab', { name: 'Guest Screen Preview' })).toBeVisible();
    await expect(page.getByRole('tab', { name: 'Rooms & Hours' })).toHaveCount(0);
    await expect(page.getByRole('tab', { name: 'Team' })).toHaveCount(0);
    await expect(page.getByRole('tab', { name: 'Daily Reports' })).toHaveCount(0);
    await expect(page.getByTestId('studio-danger-zone')).toHaveCount(0);

    // Navigate through Shifts & Tasks and Guests & Feedback via real Next.js App Router URLs
    await visibleNav.getByRole('link', { name: 'Shifts & Tasks' }).click();
    await expect(page).toHaveURL(/\/shifts$/);
    await expect(page.getByRole('heading', { name: 'Shifts & Tasks' })).toBeVisible();
    await expect(page.getByText('08:30 SA')).toHaveCount(0);

    await visibleNav.getByRole('link', { name: 'Guests & Feedback' }).click();
    await expect(page).toHaveURL(/\/guests$/);
    await expect(page.getByRole('heading', { name: 'Guests & Feedback' })).toBeVisible();

    // Refresh preserves current route (/guests) and browser Back returns to /shifts
    await page.reload();
    await expect(page).toHaveURL(/\/guests$/);
    await expect(page.getByRole('heading', { name: 'Guests & Feedback' })).toBeVisible();
    await page.goBack();
    await expect(page).toHaveURL(/\/shifts$/);
    await expect(page.getByRole('heading', { name: 'Shifts & Tasks' })).toBeVisible();

    const navAxe = await new AxeBuilder({ page })
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
      .analyze();
    const navSerious = navAxe.violations.filter(
      (v) => v.impact === 'critical' || v.impact === 'serious',
    );
    expect(navSerious, JSON.stringify(navSerious, null, 2)).toEqual([]);
  });
});
