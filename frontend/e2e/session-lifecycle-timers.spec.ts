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
  overrunWarning: boolean;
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
  overrunWarning: boolean;
  createdAt: string;
}

interface MockNextGuestReminder {
  roomId: number;
  roomName: string;
  lastFinishedSessionId: number;
  lastFinishedAt: string;
  idleMinutes: number;
  nextSessionId: number;
  nextBookingId: number;
  nextTicketNumber: number;
  nextGuestName: string;
  nextScheduledStart: string;
}

function toMin(hhmm: string): number {
  const [h, m] = hhmm.split(':').map(Number);
  return h * 60 + m;
}

function fmtMin(total: number): string {
  return `${String(Math.floor(total / 60)).padStart(2, '0')}:${String(total % 60).padStart(2, '0')}`;
}

test.describe('Ticket 05: Session Lifecycle, Server GMT+7 Timers, Confirmations, Edit & Move/Override', () => {
  test('Staff runs full Session lifecycle with live countdowns, REMIND, 2-min next-guest reminder, overrun warning, confirmations, edit, free move, and WCAG 2.1 AA', async ({
    page,
  }) => {
    const rooms: MockRoom[] = [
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
      {
        id: 2,
        studioId: 50,
        name: 'Retro Room',
        description: 'Warm lamps',
        backdropTheme: 'Vintage Cream',
        defaultDurationMinutes: 10,
        active: true,
        displayOrder: 1,
      },
    ];

    // 2026-12-25 10:05:00 GMT+7
    let serverNow = '2026-12-25T03:05:00Z';
    let revision = 5;
    let nextGuestReminders: MockNextGuestReminder[] = [];

    const bookings: MockBooking[] = [
      {
        id: 101,
        studioId: 50,
        operatingDayId: 500,
        ticketNumber: 1,
        guestName: 'Lan',
        staffNote: 'Birthday',
        createdById: 9,
        createdAt: '2026-12-25T02:50:00Z',
        sessionIds: [201, 202],
        overrunWarning: false,
      },
      {
        id: 102,
        studioId: 50,
        operatingDayId: 500,
        ticketNumber: 2,
        guestName: 'Huy',
        staffNote: '',
        createdById: 9,
        createdAt: '2026-12-25T02:51:00Z',
        sessionIds: [203],
        overrunWarning: false,
      },
      {
        id: 103,
        studioId: 50,
        operatingDayId: 500,
        ticketNumber: 3,
        guestName: 'Minh',
        staffNote: '',
        createdById: 9,
        createdAt: '2026-12-25T02:52:00Z',
        sessionIds: [204],
        overrunWarning: false,
      },
      {
        id: 104,
        studioId: 50,
        operatingDayId: 500,
        ticketNumber: 4,
        guestName: 'Vy',
        staffNote: '',
        createdById: 9,
        createdAt: '2026-12-25T02:53:00Z',
        sessionIds: [205],
        overrunWarning: false,
      },
    ];

    const sessions: MockSession[] = [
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
      {
        id: 202,
        studioId: 50,
        operatingDayId: 500,
        bookingId: 101,
        ticketNumber: 1,
        guestName: 'Lan',
        roomId: 2,
        roomName: 'Retro Room',
        sequenceOrder: 2,
        scheduledStart: '10:10',
        scheduledEnd: '10:20',
        durationMinutes: 10,
        status: 'WAITING',
        startedAt: null,
        finishedAt: null,
        overrideUsed: false,
        overrunWarning: false,
        createdAt: '2026-12-25T02:50:00Z',
      },
      {
        id: 203,
        studioId: 50,
        operatingDayId: 500,
        bookingId: 102,
        ticketNumber: 2,
        guestName: 'Huy',
        roomId: 1,
        roomName: 'Garden Room',
        sequenceOrder: 1,
        scheduledStart: '10:15',
        scheduledEnd: '10:25',
        durationMinutes: 10,
        status: 'WAITING',
        startedAt: null,
        finishedAt: null,
        overrideUsed: false,
        overrunWarning: false,
        createdAt: '2026-12-25T02:51:00Z',
      },
      {
        id: 204,
        studioId: 50,
        operatingDayId: 500,
        bookingId: 103,
        ticketNumber: 3,
        guestName: 'Minh',
        roomId: 1,
        roomName: 'Garden Room',
        sequenceOrder: 1,
        scheduledStart: '10:30',
        scheduledEnd: '10:40',
        durationMinutes: 10,
        status: 'WAITING',
        startedAt: null,
        finishedAt: null,
        overrideUsed: false,
        overrunWarning: false,
        createdAt: '2026-12-25T02:52:00Z',
      },
      {
        id: 205,
        studioId: 50,
        operatingDayId: 500,
        bookingId: 104,
        ticketNumber: 4,
        guestName: 'Vy',
        roomId: 2,
        roomName: 'Retro Room',
        sequenceOrder: 1,
        scheduledStart: '10:30',
        scheduledEnd: '10:40',
        durationMinutes: 10,
        status: 'WAITING',
        startedAt: null,
        finishedAt: null,
        overrideUsed: false,
        overrunWarning: false,
        createdAt: '2026-12-25T02:53:00Z',
      },
    ];

    const buildBoard = () => ({
      unchanged: false,
      operatingDay: {
        id: 500,
        studioId: 50,
        dayDate: '2026-12-25',
        openTime: '09:00',
        closeTime: '13:00',
        nextTicketNumber: 5,
        revision,
        serverNow,
        timezone: 'Asia/Ho_Chi_Minh',
      },
      rooms,
      bookings,
      sessions,
      nextGuestReminders,
      overrunBookingIds: bookings.filter((b) => b.overrunWarning).map((b) => b.id),
      overrunSessionIds: sessions.filter((s) => s.overrunWarning).map((s) => s.id),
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
            id: 9,
            studioId: 50,
            loginId: 'mia.staff',
            displayName: 'Mia Staff',
            role: 'STAFF',
            active: true,
          },
          studio: {
            id: 50,
            name: 'Favori Lifecycle Studio',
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
          id: 50,
          name: 'Favori Lifecycle Studio',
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
          operatingDayId: 500,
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

    await page.route('**/api/board/sessions/*/start', (route) => {
      const id = Number(route.request().url().match(/sessions\/(\d+)\/start/)?.[1]);
      const s = sessions.find((item) => item.id === id)!;
      s.status = 'ON_AIR';
      s.startedAt = serverNow;
      nextGuestReminders = nextGuestReminders.filter((r) => r.roomId !== s.roomId);
      revision++;
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          ok: true,
          changed: true,
          session: s,
          booking: bookings.find((b) => b.id === s.bookingId),
          board: buildBoard(),
          revision,
          serverNow,
        }),
      });
    });

    await page.route('**/api/board/sessions/*/finish', (route) => {
      const id = Number(route.request().url().match(/sessions\/(\d+)\/finish/)?.[1]);
      const s = sessions.find((item) => item.id === id)!;
      s.status = 'DONE';
      s.finishedAt = serverNow;
      // Clear overrun on booking 101
      const b = bookings.find((bk) => bk.id === s.bookingId);
      if (b) {
        b.overrunWarning = false;
        sessions.forEach((item) => {
          if (item.bookingId === b.id) item.overrunWarning = false;
        });
      }
      revision++;
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          ok: true,
          changed: true,
          session: s,
          booking: b,
          board: buildBoard(),
          revision,
          serverNow,
        }),
      });
    });

    await page.route('**/api/board/sessions/*/cancel', (route) => {
      const id = Number(route.request().url().match(/sessions\/(\d+)\/cancel/)?.[1]);
      const s = sessions.find((item) => item.id === id)!;
      s.status = 'CANCELED';
      s.finishedAt = serverNow;
      revision++;
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          ok: true,
          changed: true,
          session: s,
          booking: bookings.find((b) => b.id === s.bookingId),
          board: buildBoard(),
          revision,
          serverNow,
        }),
      });
    });

    await page.route('**/api/board/sessions/*/no-show', (route) => {
      const id = Number(route.request().url().match(/sessions\/(\d+)\/no-show/)?.[1]);
      const s = sessions.find((item) => item.id === id)!;
      s.status = 'NO_SHOW';
      s.finishedAt = serverNow;
      revision++;
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          ok: true,
          changed: true,
          session: s,
          booking: bookings.find((b) => b.id === s.bookingId),
          board: buildBoard(),
          revision,
          serverNow,
        }),
      });
    });

    await page.route('**/api/board/sessions/*/move', (route) => {
      const id = Number(route.request().url().match(/sessions\/(\d+)\/move/)?.[1]);
      const body = route.request().postDataJSON() as { roomId: number; scheduledStart: string; override?: boolean };
      const s = sessions.find((item) => item.id === id)!;
      const room = rooms.find((r) => r.id === body.roomId)!;
      s.roomId = room.id;
      s.roomName = room.name;
      s.scheduledStart = body.scheduledStart;
      s.scheduledEnd = fmtMin(toMin(body.scheduledStart) + s.durationMinutes);
      s.overrideUsed = Boolean(body.override);
      revision++;
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          ok: true,
          changed: true,
          session: s,
          booking: bookings.find((b) => b.id === s.bookingId),
          board: buildBoard(),
          revision,
          serverNow,
        }),
      });
    });

    await page.route('**/api/board/bookings/*', (route) => {
      if (route.request().method() !== 'PATCH') return route.fallback();
      const id = Number(route.request().url().match(/bookings\/(\d+)/)?.[1]);
      const body = route.request().postDataJSON() as { guestName?: string; staffNote?: string };
      const b = bookings.find((bk) => bk.id === id)!;
      if (body.guestName !== undefined) b.guestName = body.guestName.trim() || 'Khách';
      if (body.staffNote !== undefined) b.staffNote = body.staffNote.trim();
      sessions.forEach((s) => {
        if (s.bookingId === b.id) s.guestName = b.guestName;
      });
      revision++;
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          ok: true,
          changed: true,
          booking: b,
          board: buildBoard(),
          revision,
          serverNow,
        }),
      });
    });

    await page.route('**/api/board**', (route) => {
      const url = new URL(route.request().url());
      if (url.pathname !== '/api/board') return route.fallback();
      const since = url.searchParams.get('since');
      if (since !== null && Number(since) === revision) {
        return route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify({
            unchanged: true,
            revision,
            serverNow,
            dayDate: '2026-12-25',
            nextGuestReminders,
            overrunBookingIds: bookings.filter((b) => b.overrunWarning).map((b) => b.id),
            overrunSessionIds: sessions.filter((s) => s.overrunWarning).map((s) => s.id),
          }),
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

    // 1) Open Lan's Session 1 (10:00-10:10), inline edit Guest name & Staff note, then Invite in
    await page.getByTestId('timeline-session-201').click();
    const dialog = page.getByRole('dialog');
    await expect(dialog).toBeVisible();

    // Staff must NOT see Admin override checkbox inside Move panel
    await dialog.getByRole('button', { name: 'Move time / Room' }).click();
    await expect(dialog.getByTestId('move-session-panel')).toBeVisible();
    await expect(dialog.getByLabel(/Admin override/)).toHaveCount(0);
    await dialog.getByTestId('move-session-panel').getByRole('button', { name: 'Cancel' }).click();

    // Inline edit guestName & staffNote
    await dialog.getByRole('button', { name: 'Edit Guest / Note' }).click();
    await dialog.getByLabel('Guest name').fill('Lan Nguyen');
    await dialog.getByLabel('Staff note (optional)').fill('Birthday cake + props');
    await dialog.getByRole('button', { name: 'Save changes' }).click();
    await expect(dialog).toContainText('#1 · Lan Nguyen');
    await expect(dialog).toContainText('Birthday cake + props');

    // Invite in -> transitions to ON_AIR with live drift-free countdown
    await dialog.getByRole('button', { name: 'Invite in' }).click();
    await expect(dialog.getByTestId('session-detail-status-banner')).toContainText('On air');
    await expect(dialog.getByTestId('session-detail-countdown')).toContainText(/Time remaining: \d{2}:\d{2}/);

    // Close modal -> verify live countdown also appears on Room card & Timeline
    await dialog.getByRole('button', { name: 'Close', exact: true }).last().click();
    await expect(page.getByTestId('room-card-1')).toContainText('On air');
    await expect(page.getByTestId('room-card-1')).toContainText(/left/);

    // 2) Simulate server-driven ON_AIR -> REMIND + chained overrunWarning on next 2s poll!
    serverNow = '2026-12-25T03:15:30Z'; // 10:15:30 GMT+7 (past 10:15 end & past 10:10 Session 2 start!)
    sessions[0].status = 'REMIND';
    sessions[0].overrunWarning = true;
    sessions[1].overrunWarning = true;
    bookings[0].overrunWarning = true;
    revision++;

    // Room card & Timeline unmistakably highlight REMIND + Overrun without clicking anything!
    await expect(page.getByTestId('room-card-1')).toContainText('Wrap-up due', { timeout: 6000 });
    await expect(page.getByTestId('timeline-session-201')).toHaveAttribute('data-status', 'REMIND');
    await expect(page.getByTestId('timeline-session-201')).toContainText('Overrun');

    // Open REMIND session -> Finish requires confirmation dialog!
    await page.getByTestId('timeline-session-201').click();
    await expect(dialog).toContainText('Chained Session overrun');
    await dialog.getByRole('button', { name: 'Finish Session' }).click();
    await expect(dialog.getByTestId('confirm-finish-dialog')).toBeVisible();

    // Run WCAG 2.1 AA axe-core check while modal + confirmation dialog are open
    const modalAxe = await new AxeBuilder({ page })
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
      .analyze();
    const modalSerious = modalAxe.violations.filter(
      (v) => v.impact === 'critical' || v.impact === 'serious',
    );
    expect(modalSerious, JSON.stringify(modalSerious, null, 2)).toEqual([]);

    await dialog.getByRole('button', { name: 'Confirm Finish' }).click();
    await expect(dialog.getByTestId('session-detail-status-banner')).toContainText('Done');
    await dialog.getByRole('button', { name: 'Close', exact: true }).last().click();

    // 3) Simulate 2-minute shared next-guest reminder arriving on delta poll (no revision change!)
    serverNow = '2026-12-25T03:17:30Z';
    nextGuestReminders = [
      {
        roomId: 1,
        roomName: 'Garden Room',
        lastFinishedSessionId: 201,
        lastFinishedAt: '2026-12-25T03:15:30Z',
        idleMinutes: 2,
        nextSessionId: 203,
        nextBookingId: 102,
        nextTicketNumber: 2,
        nextGuestName: 'Huy',
        nextScheduledStart: '10:15',
      },
    ];
    await expect(page.getByTestId('next-guest-reminders-banner')).toBeVisible({ timeout: 6000 });
    await expect(page.getByTestId('next-guest-reminders-banner')).toContainText('Garden Room finished 2m ago');

    // Quick Invite from shared reminder banner -> starts Huy (#2) and clears banner!
    await page.getByTestId('next-guest-reminders-banner').getByRole('button', { name: 'Invite #2 in' }).click();
    await expect(page.getByTestId('next-guest-reminders-banner')).toHaveCount(0);
    await expect(page.getByTestId('timeline-session-203')).toHaveAttribute('data-status', 'ON_AIR');

    // 4) Cancel Minh (#3) with confirmation dialog & Mark Vy (#4) as No-Show with confirmation dialog
    await page.getByTestId('timeline-session-204').click();
    await dialog.getByRole('button', { name: 'Cancel Session' }).click();
    await expect(dialog.getByTestId('confirm-cancel-dialog')).toBeVisible();
    await dialog.getByRole('button', { name: 'Confirm Cancel' }).click();
    await expect(dialog.getByTestId('session-detail-status-banner')).toContainText('Canceled');
    await dialog.getByRole('button', { name: 'Close', exact: true }).last().click();

    await page.getByTestId('timeline-session-205').click();
    await dialog.getByRole('button', { name: 'Mark no-show' }).click();
    await expect(dialog.getByTestId('confirm-no-show-dialog')).toBeVisible();
    await dialog.getByRole('button', { name: 'Confirm No-Show' }).click();
    await expect(dialog.getByTestId('session-detail-status-banner')).toContainText('No-show');
    await dialog.getByRole('button', { name: 'Close', exact: true }).last().click();

    // Verify terminated history strip renders distinct Canceled + No-show badges
    await expect(page.getByTestId('terminated-sessions-strip')).toContainText('Canceled');
    await expect(page.getByTestId('terminated-sessions-strip')).toContainText('No-show');

    // 5) Free move Lan's Session 2 (202) from Retro Room 10:10 -> Garden Room 11:00
    await page.getByTestId('timeline-session-202').click();
    await dialog.getByRole('button', { name: 'Move time / Room' }).click();
    await dialog.getByLabel('Target Room').selectOption('1');
    await dialog.getByLabel('Target start time (GMT+7)').selectOption('11:00');
    await dialog.getByRole('button', { name: 'Confirm Move' }).click();
    await expect(dialog).toContainText('Garden Room · 11:00–11:10');
    await dialog.getByRole('button', { name: 'Close', exact: true }).last().click();

    // Final WCAG 2.1 AA axe-core check on populated board showing statuses & history strip
    const boardAxe = await new AxeBuilder({ page })
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
      .analyze();
    const boardSerious = boardAxe.violations.filter(
      (v) => v.impact === 'critical' || v.impact === 'serious',
    );
    expect(boardSerious, JSON.stringify(boardSerious, null, 2)).toEqual([]);
  });

  test('Co-Admin sees bounded Admin override toggle and can move a WAITING Session with Room overlap', async ({
    page,
  }) => {
    const rooms: MockRoom[] = [
      {
        id: 1,
        studioId: 51,
        name: 'Garden Room',
        description: '',
        backdropTheme: 'Botanical',
        defaultDurationMinutes: 15,
        active: true,
        displayOrder: 0,
      },
    ];
    const serverNow = '2026-12-25T03:00:00Z';
    let revision = 2;

    const bookings: MockBooking[] = [
      {
        id: 301,
        studioId: 51,
        operatingDayId: 501,
        ticketNumber: 1,
        guestName: 'Lan',
        staffNote: '',
        createdById: 2,
        createdAt: serverNow,
        sessionIds: [401],
        overrunWarning: false,
      },
      {
        id: 302,
        studioId: 51,
        operatingDayId: 501,
        ticketNumber: 2,
        guestName: 'Huy',
        staffNote: '',
        createdById: 2,
        createdAt: serverNow,
        sessionIds: [402],
        overrunWarning: false,
      },
    ];

    const sessions: MockSession[] = [
      {
        id: 401,
        studioId: 51,
        operatingDayId: 501,
        bookingId: 301,
        ticketNumber: 1,
        guestName: 'Lan',
        roomId: 1,
        roomName: 'Garden Room',
        sequenceOrder: 1,
        scheduledStart: '10:00',
        scheduledEnd: '10:15',
        durationMinutes: 15,
        status: 'WAITING',
        startedAt: null,
        finishedAt: null,
        overrideUsed: false,
        overrunWarning: false,
        createdAt: serverNow,
      },
      {
        id: 402,
        studioId: 51,
        operatingDayId: 501,
        bookingId: 302,
        ticketNumber: 2,
        guestName: 'Huy',
        roomId: 1,
        roomName: 'Garden Room',
        sequenceOrder: 1,
        scheduledStart: '10:30',
        scheduledEnd: '10:45',
        durationMinutes: 15,
        status: 'WAITING',
        startedAt: null,
        finishedAt: null,
        overrideUsed: false,
        overrunWarning: false,
        createdAt: serverNow,
      },
    ];

    const buildBoard = () => ({
      unchanged: false,
      operatingDay: {
        id: 501,
        studioId: 51,
        dayDate: '2026-12-25',
        openTime: '09:00',
        closeTime: '13:00',
        nextTicketNumber: 3,
        revision,
        serverNow,
        timezone: 'Asia/Ho_Chi_Minh',
      },
      rooms,
      bookings,
      sessions,
      nextGuestReminders: [],
      overrunBookingIds: [],
      overrunSessionIds: [],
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
            id: 2,
            studioId: 51,
            loginId: 'co.admin',
            displayName: 'Co Admin',
            role: 'CO_ADMIN',
            active: true,
          },
          studio: {
            id: 51,
            name: 'Favori Override Studio',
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
          id: 51,
          name: 'Favori Override Studio',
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
          operatingDayId: 501,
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
    await page.route('**/api/board/sessions/402/move', (route) => {
      const body = route.request().postDataJSON() as { roomId: number; scheduledStart: string; override?: boolean };
      if (!body.override) {
        return route.fulfill({
          status: 409,
          contentType: 'application/json',
          body: JSON.stringify({
            code: 'SLOT_CONFLICT',
            params: { roomName: 'Garden Room', scheduledStart: body.scheduledStart },
            message: 'Conflict',
          }),
        });
      }
      sessions[1].scheduledStart = body.scheduledStart;
      sessions[1].scheduledEnd = fmtMin(toMin(body.scheduledStart) + 15);
      sessions[1].overrideUsed = true;
      revision++;
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          ok: true,
          changed: true,
          session: sessions[1],
          booking: bookings[1],
          board: buildBoard(),
          revision,
          serverNow,
        }),
      });
    });
    await page.route('**/api/board**', (route) => {
      const url = new URL(route.request().url());
      if (url.pathname !== '/api/board') return route.fallback();
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(buildBoard()),
      });
    });

    await page.goto('/');
    await page.getByRole('button', { name: /EN — English/ }).click();

    await page.getByTestId('timeline-session-402').click();
    const dialog = page.getByRole('dialog');
    await dialog.getByRole('button', { name: 'Move time / Room' }).click();

    // Without override checked -> 409 SLOT_CONFLICT inline error
    await dialog.getByLabel('Target start time (GMT+7)').selectOption('10:05');
    await dialog.getByRole('button', { name: 'Confirm Move' }).click();
    await expect(dialog.locator('.inline-alert[role="alert"]')).toContainText(
      'conflicts with another active Session',
    );

    // Check Admin override toggle (only available to Owner Admin / Co-Admin) and submit -> succeeds!
    const overrideCheckbox = dialog.getByLabel(/Admin override/);
    await expect(overrideCheckbox).toBeVisible();
    await overrideCheckbox.check();
    await dialog.getByRole('button', { name: 'Confirm Move' }).click();

    await expect(dialog).toContainText('Admin override');
    await dialog.getByRole('button', { name: 'Close', exact: true }).last().click();

    // Both overlapping Sessions remain visible on the Timeline (stacked lane)
    await expect(page.getByTestId('timeline-session-401')).toBeVisible();
    await expect(page.getByTestId('timeline-session-402')).toBeVisible();
    await expect(page.getByTestId('timeline-session-402')).toContainText('10:05–10:20');
  });
});
