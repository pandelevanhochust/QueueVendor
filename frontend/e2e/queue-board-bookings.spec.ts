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

interface MockBooking {
  id: number;
  studioId: number;
  operatingDayId: number;
  ticketNumber: number;
  guestName: string;
  staffNote: string;
  createdById: number;
  createdAt: string;
  sessionIds: number[];
}

interface MockSession {
  id: number;
  studioId: number;
  operatingDayId: number;
  bookingId: number;
  ticketNumber: number;
  guestName: string;
  roomId: number;
  roomName: string;
  sequenceOrder: number;
  scheduledStart: string;
  scheduledEnd: string;
  durationMinutes: number;
  status: 'WAITING' | 'ON_AIR' | 'REMIND' | 'DONE' | 'CANCELED' | 'NO_SHOW';
  startedAt: string | null;
  finishedAt: string | null;
  overrideUsed: boolean;
  createdAt: string;
}

function toMin(hhmm: string): number {
  const [h, m] = hhmm.split(':').map(Number);
  return h * 60 + m;
}

function fmtMin(total: number): string {
  return `${String(Math.floor(total / 60)).padStart(2, '0')}:${String(total % 60).padStart(2, '0')}`;
}

test.describe('Ticket 04: Queue Board, Chained Multi-Room Bookings, Keyboard Nav & Offline Resilience', () => {
  test('creates single-room multi-round and cross-room chained bookings, handles 409 conflicts inline, supports keyboard nav, and passes WCAG 2.1 AA', async ({
    page,
  }) => {
    const rooms: MockRoom[] = [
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
      {
        id: 2,
        studioId: 30,
        name: 'Retro Room',
        description: 'Warm lamps',
        backdropTheme: 'Vintage Cream',
        defaultDurationMinutes: 10,
        active: true,
        displayOrder: 1,
      },
    ];
    const bookings: MockBooking[] = [];
    const sessions: MockSession[] = [];
    let nextBookingId = 100;
    let nextSessionId = 200;
    let nextTicket = 1;
    let revision = 1;
    // 2026-12-25 10:15 GMT+7
    const serverNow = '2026-12-25T03:15:00Z';

    const buildBoard = () => ({
      unchanged: false,
      operatingDay: {
        id: 700,
        studioId: 30,
        dayDate: '2026-12-25',
        openTime: '09:00',
        closeTime: '13:00',
        nextTicketNumber: nextTicket,
        revision,
        serverNow,
        timezone: 'Asia/Ho_Chi_Minh',
      },
      rooms,
      bookings,
      sessions,
      revision,
      serverNow,
    });

    await page.route('**/api/auth/me', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          authenticated: true,
          account: {
            id: 5,
            studioId: 30,
            loginId: 'mia.staff',
            displayName: 'Mia Staff',
            role: 'STAFF',
            active: true,
          },
          studio: {
            id: 30,
            name: 'Favori Board Studio',
            defaultOpenTime: '09:00',
            defaultCloseTime: '13:00',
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
          name: 'Favori Board Studio',
          defaultOpenTime: '09:00',
          defaultCloseTime: '13:00',
          cleaningIntervalMinutes: 120,
        }),
      }),
    );

    await page.route('**/api/operating-day/today', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(buildBoard().operatingDay),
      }),
    );

    await page.route('**/api/rooms**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ rooms }),
      }),
    );

    await page.route('**/api/state**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ options: [], nextGuest: 1, checkedIn: [], activeGuest: null, revision: 1 }),
      }),
    );
    await page.route('**/api/cleaning/status**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          operatingDayId: 700,
          dayDate: '2026-12-25',
          timezone: 'Asia/Ho_Chi_Minh',
          serverNow,
          revision: 0,
          openTime: '09:00',
          closeTime: '13:00',
          withinOperatingHours: true,
          intervalMinutes: 120,
          checklist: [],
          status: 'UPCOMING',
          isDue: false,
          nextDueAt: null,
          nextDueTime: null,
          snoozedUntil: null,
          snoozedUntilTime: null,
          activeTask: null,
          history: [],
        }),
      }),
    );

    await page.route('**/api/board/bookings', async (route) => {
      const body = route.request().postDataJSON() as {
        guestName?: string;
        staffNote?: string;
        segments: Array<{ roomId: number; scheduledStart: string; durationMinutes: number }>;
      };
      const sorted = [...body.segments].sort((a, b) => toMin(a.scheduledStart) - toMin(b.scheduledStart));

      // Validate same-booking overlap
      for (let i = 0; i < sorted.length - 1; i++) {
        const aEnd = toMin(sorted[i].scheduledStart) + sorted[i].durationMinutes;
        const bStart = toMin(sorted[i + 1].scheduledStart);
        if (bStart < aEnd) {
          return route.fulfill({
            status: 409,
            contentType: 'application/json',
            body: JSON.stringify({
              code: 'BOOKING_OVERLAP',
              params: {},
              message: 'Booking overlap',
            }),
          });
        }
      }

      // Validate room overlap
      for (const seg of sorted) {
        const sStart = toMin(seg.scheduledStart);
        const sEnd = sStart + seg.durationMinutes;
        const conflict = sessions.find(
          (ex) =>
            ex.roomId === seg.roomId &&
            ['WAITING', 'ON_AIR', 'REMIND'].includes(ex.status) &&
            sStart < toMin(ex.scheduledEnd) &&
            toMin(ex.scheduledStart) < sEnd,
        );
        if (conflict) {
          return route.fulfill({
            status: 409,
            contentType: 'application/json',
            body: JSON.stringify({
              code: 'SLOT_CONFLICT',
              params: { roomName: conflict.roomName, scheduledStart: seg.scheduledStart },
              message: 'Slot conflict',
            }),
          });
        }
      }

      const bookingId = nextBookingId++;
      const ticketNumber = nextTicket++;
      const guestName = body.guestName?.trim() || 'Khách';
      const createdSessions: MockSession[] = sorted.map((seg, idx) => {
        const room = rooms.find((r) => r.id === seg.roomId)!;
        const startMin = toMin(seg.scheduledStart);
        return {
          id: nextSessionId++,
          studioId: 30,
          operatingDayId: 700,
          bookingId,
          ticketNumber,
          guestName,
          roomId: room.id,
          roomName: room.name,
          sequenceOrder: idx + 1,
          scheduledStart: seg.scheduledStart,
          scheduledEnd: fmtMin(startMin + seg.durationMinutes),
          durationMinutes: seg.durationMinutes,
          status: 'WAITING',
          startedAt: null,
          finishedAt: null,
          overrideUsed: false,
          createdAt: serverNow,
        };
      });
      const booking: MockBooking = {
        id: bookingId,
        studioId: 30,
        operatingDayId: 700,
        ticketNumber,
        guestName,
        staffNote: body.staffNote?.trim() || '',
        createdById: 5,
        createdAt: serverNow,
        sessionIds: createdSessions.map((s) => s.id),
      };
      bookings.push(booking);
      sessions.push(...createdSessions);
      revision++;
      const board = buildBoard();
      return route.fulfill({
        status: 201,
        contentType: 'application/json',
        body: JSON.stringify({ ok: true, booking, sessions: createdSessions, board, revision, serverNow }),
      });
    });

    await page.route('**/api/board**', (route) => {
      if (route.request().url().includes('/bookings')) return route.fallback();
      const url = new URL(route.request().url());
      const since = url.searchParams.get('since');
      if (since !== null && Number(since) === revision) {
        return route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify({ unchanged: true, revision, serverNow, dayDate: '2026-12-25' }),
        });
      }
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(buildBoard()),
      });
    });

    await page.goto('/');
    await page.getByRole('button', { name: /EN — English/ }).click();

    // Native <button> Room cards visible with counts and >= 44px touch targets
    const gardenCardBtn = page.getByTestId('room-card-1').getByRole('button', { name: /Garden Room/ });
    const retroCardBtn = page.getByTestId('room-card-2').getByRole('button', { name: /Retro Room/ });
    await expect(gardenCardBtn).toBeVisible();
    await expect(retroCardBtn).toBeVisible();

    const cardBox = await gardenCardBtn.boundingBox();
    expect(cardBox?.height ?? 0).toBeGreaterThanOrEqual(44);
    expect(cardBox?.width ?? 0).toBeGreaterThanOrEqual(44);

    // Layout toggle defaults to horizontal, switches to vertical (Timeline on left ~7/10, Active Rooms on right ~3/10)
    await expect(page.getByTestId('queue-board-content')).toHaveAttribute('data-layout', 'horizontal');
    await expect(page.getByTestId('board-layout-horizontal')).toHaveAttribute('aria-pressed', 'true');
    await page.getByTestId('board-layout-vertical').click();
    await expect(page.getByTestId('queue-board-content')).toHaveAttribute('data-layout', 'vertical');
    await expect(page.getByTestId('board-layout-vertical')).toHaveAttribute('aria-pressed', 'true');
    if ((page.viewportSize()?.width ?? 1280) > 1024) {
      const timelineBox = await page.locator('.queue-timeline-pane').boundingBox();
      const roomsBox = await page.locator('.queue-rooms-pane').boundingBox();
      expect(timelineBox && roomsBox).toBeTruthy();
      expect(timelineBox!.x).toBeLessThan(roomsBox!.x);
      const ratio = timelineBox!.width / (timelineBox!.width + roomsBox!.width);
      expect(ratio).toBeGreaterThan(0.65);
      expect(ratio).toBeLessThan(0.75);
    }
    await page.getByTestId('board-layout-horizontal').click();
    await expect(page.getByTestId('queue-board-content')).toHaveAttribute('data-layout', 'horizontal');

    // Live GMT+7 "Now" line rendered on the 5-minute timeline
    await expect(page.getByTestId('timeline-now-line')).toBeVisible();
    await expect(page.getByTestId('timeline-now-line')).toContainText('10:15');

    // Timeline free slot button has localized aria-label and >= 44x44px touch target
    const slot1000 = page.getByRole('button', { name: 'Book Garden Room at 10:00' });
    await expect(slot1000).toBeVisible();
    const slotBox = await slot1000.boundingBox();
    expect(slotBox?.width ?? 0).toBeGreaterThanOrEqual(44);
    expect(slotBox?.height ?? 0).toBeGreaterThanOrEqual(44);

    // Keyboard navigation on the timeline: focus slot 10:00 and move right with ArrowRight to 10:05
    await slot1000.focus();
    await expect(slot1000).toBeFocused();
    await page.keyboard.press('ArrowRight');
    const slot1005 = page.getByRole('button', { name: 'Book Garden Room at 10:05' });
    await expect(slot1005).toBeFocused();

    // Open Booking modal via keyboard Enter on 10:00 slot and create a single-room 2-round booking
    await slot1000.focus();
    await page.keyboard.press('Enter');
    const dialog = page.getByRole('dialog');
    await expect(dialog).toBeVisible();

    await dialog.getByLabel('Guest name').fill('Lan');
    await dialog.getByLabel('Staff note (optional)').fill('Birthday props');
    // Add consecutive round in same Room (10:15-10:30)
    await dialog.getByRole('button', { name: 'Add consecutive Session (same Room)' }).click();
    await expect(dialog.getByText('10:00–10:30')).toBeVisible();

    await dialog.getByRole('button', { name: 'Create Booking', exact: true }).click();
    await expect(dialog).toHaveCount(0);

    // Verify both sessions appear on the timeline under ticket #1 and Room card count updated
    await expect(page.getByRole('button', { name: /#1 Lan.*10:00–10:15.*Garden Room/ })).toBeVisible();
    await expect(page.getByRole('button', { name: /#1 Lan.*10:15–10:30.*Garden Room/ })).toBeVisible();
    await expect(page.getByTestId('room-card-1')).toContainText('2 waiting');

    // Now create a cross-room chained Booking: Garden Room (10:30-10:45) -> Retro Room (10:45-10:55)
    await page.getByRole('button', { name: 'Book Garden Room at 10:30' }).click();
    await expect(dialog).toBeVisible();
    await dialog.getByLabel('Guest name').fill('Huy');
    await dialog.getByRole('button', { name: 'Chain another Room' }).click();

    // Verify 2nd segment auto-filled with Retro Room at 10:45
    await expect(dialog.getByLabel('Room (Session 2)')).toHaveValue('2');
    await expect(dialog.getByLabel('Start time (Session 2)')).toHaveValue('10:45');

    // First test inline 409 conflict: temporarily change Session 1 to 10:10 (overlaps Lan) -> shows inline alert
    await dialog.getByLabel('Start time (Session 1)').selectOption('10:10');
    await dialog.getByRole('button', { name: 'Create Booking', exact: true }).click();
    await expect(dialog.locator('.inline-alert[role="alert"]')).toContainText(
      'conflicts with another active Session',
    );

    // Fix Session 1 back to 10:30 and submit cleanly
    await dialog.getByLabel('Start time (Session 1)').selectOption('10:30');
    await dialog.getByRole('button', { name: 'Create Booking', exact: true }).click();
    await expect(dialog).toHaveCount(0);

    // Both chained sessions under ticket #2 appear across Garden Room and Retro Room
    await expect(page.getByRole('button', { name: /#2 Huy.*10:30–10:45.*Garden Room/ })).toBeVisible();
    await expect(page.getByRole('button', { name: /#2 Huy.*10:45–10:55.*Retro Room/ })).toBeVisible();

    // Clicking a chained Session opens Booking detail modal showing the full multi-room itinerary
    await page.getByRole('button', { name: /#2 Huy.*10:30–10:45.*Garden Room/ }).click();
    await expect(dialog).toBeVisible();
    await expect(dialog).toContainText('#2');
    await expect(dialog).toContainText('Garden Room');
    await expect(dialog).toContainText('Retro Room');
    await dialog.getByRole('button', { name: /Close/ }).first().click();

    // WCAG 2.1 AA axe-core check on populated Queue Board
    const boardAxe = await new AxeBuilder({ page })
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
      .analyze();
    const boardSerious = boardAxe.violations.filter(
      (v) => v.impact === 'critical' || v.impact === 'serious',
    );
    expect(boardSerious, JSON.stringify(boardSerious, null, 2)).toEqual([]);
  });

  test('shows persistent offline/stale banner on board poll failure and recovers on Retry', async ({
    page,
  }) => {
    let failBoard = false;
    let revision = 1;
    const serverNow = '2026-12-25T03:15:00Z';
    const rooms: MockRoom[] = [
      {
        id: 1,
        studioId: 31,
        name: 'Garden Room',
        description: '',
        backdropTheme: 'Botanical',
        defaultDurationMinutes: 10,
        active: true,
        displayOrder: 0,
      },
    ];

    await page.route('**/api/auth/me', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          authenticated: true,
          account: {
            id: 5,
            studioId: 31,
            loginId: 'mia.staff',
            displayName: 'Mia Staff',
            role: 'STAFF',
            active: true,
          },
          studio: {
            id: 31,
            name: 'Favori Offline Test',
            defaultOpenTime: '09:00',
            defaultCloseTime: '13:00',
          },
        }),
      }),
    );
    await page.route('**/api/studio/settings', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          id: 31,
          name: 'Favori Offline Test',
          defaultOpenTime: '09:00',
          defaultCloseTime: '13:00',
          cleaningIntervalMinutes: 120,
        }),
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
          closeTime: '13:00',
          nextTicketNumber: 1,
          revision,
          serverNow,
          timezone: 'Asia/Ho_Chi_Minh',
        }),
      }),
    );
    await page.route('**/api/rooms**', (route) =>
      route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ rooms }) }),
    );
    await page.route('**/api/state**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ options: [], nextGuest: 1, checkedIn: [], activeGuest: null, revision: 1 }),
      }),
    );
    await page.route('**/api/cleaning/status**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          operatingDayId: 700,
          dayDate: '2026-12-25',
          timezone: 'Asia/Ho_Chi_Minh',
          serverNow,
          revision: 0,
          openTime: '09:00',
          closeTime: '13:00',
          withinOperatingHours: true,
          intervalMinutes: 120,
          checklist: [],
          status: 'UPCOMING',
          isDue: false,
          nextDueAt: null,
          nextDueTime: null,
          snoozedUntil: null,
          snoozedUntilTime: null,
          activeTask: null,
          history: [],
        }),
      }),
    );
    await page.route('**/api/board**', (route) => {
      if (failBoard) {
        return route.abort('failed');
      }
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          unchanged: false,
          operatingDay: {
            id: 701,
            studioId: 31,
            dayDate: '2026-12-25',
            openTime: '09:00',
            closeTime: '13:00',
            nextTicketNumber: 1,
            revision,
            serverNow,
            timezone: 'Asia/Ho_Chi_Minh',
          },
          rooms,
          bookings: [],
          sessions: [],
          revision,
          serverNow,
        }),
      });
    });

    await page.goto('/');
    await page.getByRole('button', { name: /EN — English/ }).click();
    await expect(page.getByTestId('room-card-1').getByRole('button', { name: /Garden Room/ })).toBeVisible();

    // Simulate network drop on subsequent 2s poll -> offline banner appears
    failBoard = true;
    const offlineBanner = page.locator('.inline-alert[role="status"], .inline-alert[role="alert"]');
    await expect(offlineBanner).toContainText(/Offline|Connection lost/i, { timeout: 6000 });

    // Restore network and click Retry -> banner disappears
    failBoard = false;
    revision++;
    await page.getByRole('button', { name: 'Retry' }).click();
    await expect(offlineBanner).toHaveCount(0);
  });
});
