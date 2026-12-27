import { test, expect } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';

const MOCK_BOARD = {
  options: [],
  nextGuest: 1,
  checkedIn: [],
  activeGuest: null,
  revision: 1,
};

const MOCK_STUDIO_SETTINGS = {
  id: 10,
  name: 'Favori Q1',
  defaultOpenTime: '09:00',
  defaultCloseTime: '21:00',
  cleaningIntervalMinutes: 120,
};

const MOCK_OPERATING_DAY = {
  id: 100,
  studioId: 10,
  dayDate: '2026-12-25',
  openTime: '09:00',
  closeTime: '21:00',
  nextTicketNumber: 1,
  revision: 0,
  serverNow: '2026-12-25T03:00:00Z',
  timezone: 'Asia/Ho_Chi_Minh',
};

const MOCK_ROOMS = {
  rooms: [
    {
      id: 1,
      studioId: 10,
      name: 'Phòng vườn',
      description: '',
      backdropTheme: '',
      defaultDurationMinutes: 10,
      active: true,
      displayOrder: 0,
    },
  ],
};

test.describe('Multi-Studio Sign-Up, Unified Login, Session Expiry & Team Hierarchy', () => {
  test('Sign-Up page validates inline, creates Studio + Owner Admin, and passes WCAG 2.1 AA', async ({ page }) => {
    let authed = false;
    const ownerSession = {
      authenticated: true,
      account: {
        id: 1,
        studioId: 10,
        loginId: 'owner@favori.vn',
        displayName: 'Minh Anh',
        role: 'OWNER_ADMIN',
        active: true,
      },
      studio: {
        id: 10,
        name: 'Favori Q1',
        defaultOpenTime: '09:00',
        defaultCloseTime: '21:00',
      },
    };

    await page.route('**/api/auth/me', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(authed ? ownerSession : { authenticated: false, account: null, studio: null }),
      }),
    );
    await page.route('**/api/auth/signup', (route) => {
      authed = true;
      return route.fulfill({
        status: 201,
        contentType: 'application/json',
        body: JSON.stringify(ownerSession),
      });
    });
    await page.route('**/api/state**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(MOCK_BOARD),
      }),
    );
    await page.route('**/api/board**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          unchanged: false,
          operatingDay: MOCK_OPERATING_DAY,
          rooms: MOCK_ROOMS.rooms,
          bookings: [],
          sessions: [],
          revision: 0,
          serverNow: MOCK_OPERATING_DAY.serverNow,
        }),
      }),
    );
    await page.route('**/api/rooms**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(MOCK_ROOMS),
      }),
    );
    await page.route('**/api/operating-day/today', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(MOCK_OPERATING_DAY),
      }),
    );
    await page.route('**/api/studio/settings', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(MOCK_STUDIO_SETTINGS),
      }),
    );
    await page.route('**/api/task**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ tags: [], assignableStaff: [], tasks: [], myDueTasks: [], hasMyDue: false, history: [] }),
      }),
    );

    await page.goto('/signup');
    await expect(page.getByRole('heading', { name: 'Tạo Studio mới' })).toBeVisible();
    await expect(page.getByRole('button', { name: /EN — English/ })).toBeVisible();

    // WCAG 2.1 AA check on Sign-Up page
    const signupAxe = await new AxeBuilder({ page })
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
      .analyze();
    const signupSerious = signupAxe.violations.filter(
      (v) => v.impact === 'critical' || v.impact === 'serious',
    );
    expect(signupSerious, JSON.stringify(signupSerious, null, 2)).toEqual([]);

    // Inline validation error on empty submit
    await page.getByRole('button', { name: 'Tạo Studio', exact: true }).click();
    await expect(page.locator('.inline-alert[role="alert"]')).toContainText('Vui lòng điền đầy đủ');

    // Fill valid Studio Sign-Up form and submit
    await page.getByLabel('Tên Studio').fill('Favori Q1');
    await page.getByLabel('Tên Chủ quản trị').fill('Minh Anh');
    await page.getByLabel('Email').fill('owner@favori.vn');
    await page.getByLabel(/Mật khẩu/).fill('password123');
    await page.getByRole('button', { name: 'Tạo Studio', exact: true }).click();

    await expect(page).toHaveURL(/\/$/);
    await expect(page.locator('header').getByText('Favori Q1')).toBeVisible();
  });

  test('Owner Admin manages Co-Admin & Staff in Team UI and passes WCAG 2.1 AA', async ({ page }) => {
    const accounts = [
      {
        id: 1,
        studioId: 10,
        loginId: 'owner@favori.vn',
        displayName: 'Minh Anh',
        role: 'OWNER_ADMIN',
        active: true,
      },
    ];
    let nextId = 2;

    await page.route('**/api/auth/me', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          authenticated: true,
          account: accounts[0],
          studio: { id: 10, name: 'Favori Q1', defaultOpenTime: '09:00', defaultCloseTime: '21:00' },
        }),
      }),
    );
    await page.route('**/api/state**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(MOCK_BOARD),
      }),
    );
    await page.route('**/api/board**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          unchanged: false,
          operatingDay: MOCK_OPERATING_DAY,
          rooms: MOCK_ROOMS.rooms,
          bookings: [],
          sessions: [],
          revision: 0,
          serverNow: MOCK_OPERATING_DAY.serverNow,
        }),
      }),
    );
    await page.route('**/api/rooms**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(MOCK_ROOMS),
      }),
    );
    await page.route('**/api/operating-day/today', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(MOCK_OPERATING_DAY),
      }),
    );
    await page.route('**/api/studio/settings', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(MOCK_STUDIO_SETTINGS),
      }),
    );
    await page.route('**/api/task**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ tags: [], assignableStaff: [], tasks: [], myDueTasks: [], hasMyDue: false, history: [] }),
      }),
    );
    await page.route('**/api/team/accounts', async (route) => {
      const req = route.request();
      if (req.method() === 'GET') {
        return route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify({ accounts }),
        });
      }
      if (req.method() === 'POST') {
        const body = req.postDataJSON() as {
          loginId: string;
          displayName: string;
          role: string;
        };
        const created = {
          id: nextId++,
          studioId: 10,
          loginId: body.loginId.trim().toLowerCase(),
          displayName: body.displayName.trim(),
          role: body.role || 'STAFF',
          active: true,
        };
        accounts.push(created);
        return route.fulfill({
          status: 201,
          contentType: 'application/json',
          body: JSON.stringify(created),
        });
      }
      return route.continue();
    });
    await page.route('**/api/team/accounts/*/password', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ ok: true }),
      }),
    );
    await page.route('**/api/team/accounts/*', (route) => {
      const url = route.request().url();
      const id = Number(url.split('/').pop());
      if (route.request().method() === 'DELETE') {
        const idx = accounts.findIndex((a) => a.id === id);
        if (idx >= 0) accounts.splice(idx, 1);
        return route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify({ ok: true }),
        });
      }
      return route.continue();
    });

    await page.goto('/');
    // Switch to English so assertions are readable and also test bilingual Team UI
    await page.getByRole('button', { name: /EN — English/ }).click();

    await page.locator('nav:visible').getByRole('link', { name: 'Studio Admin' }).click();
    await page.getByRole('tab', { name: 'Team' }).click();
    await expect(page.getByRole('heading', { name: 'Studio Team' })).toBeVisible();

    // Create a Co-Admin account
    await page.getByLabel('Display name').fill('Linh Co-Admin');
    await page.getByLabel('Email or username').fill('linh@favori.vn');
    await page.getByLabel('Role').selectOption('CO_ADMIN');
    await page.getByLabel(/Temporary password/).fill('password123');
    await page.getByRole('button', { name: 'Create account', exact: true }).click();

    await expect(page.getByText('Linh Co-Admin', { exact: true })).toBeVisible();
    await expect(page.getByText('linh@favori.vn', { exact: true })).toBeVisible();

    // WCAG 2.1 AA check on Studio Admin -> Team tab
    const teamAxe = await new AxeBuilder({ page })
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
      .analyze();
    const teamSerious = teamAxe.violations.filter(
      (v) => v.impact === 'critical' || v.impact === 'serious',
    );
    expect(teamSerious, JSON.stringify(teamSerious, null, 2)).toEqual([]);

    // Delete the Co-Admin with confirmation
    await page.getByRole('button', { name: 'Delete' }).first().click();
    await page.getByRole('button', { name: 'Delete' }).last().click();
    await expect(page.getByText('linh@favori.vn')).not.toBeVisible();

    // Open Account menu and test in-app Change Password modal
    await page.route('**/api/auth/password', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ ok: true }),
      }),
    );
    await page.getByRole('button', { name: /Account menu/ }).click();
    await page.getByRole('menuitem', { name: 'Change password' }).click();
    await page.getByLabel('Current password').fill('password123');
    await page.getByLabel('New password', { exact: true }).fill('newpassword99');
    await page.getByLabel('Confirm new password').fill('newpassword99');
    await page.getByRole('button', { name: 'Update password', exact: true }).click();
    await expect(page.getByRole('dialog')).toHaveCount(0);
  });

  test('Co-Admin sees Staff-only Team controls, and expired Admin session redirects cleanly to Login', async ({
    page,
  }) => {
    let expireSession = false;

    await page.route('**/api/auth/me', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          authenticated: true,
          account: {
            id: 2,
            studioId: 10,
            loginId: 'co@favori.vn',
            displayName: 'Linh Co-Admin',
            role: 'CO_ADMIN',
            active: true,
          },
          studio: { id: 10, name: 'Favori Q1', defaultOpenTime: '09:00', defaultCloseTime: '21:00' },
        }),
      }),
    );
    await page.route('**/api/team/accounts', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          accounts: [
            {
              id: 1,
              studioId: 10,
              loginId: 'owner@favori.vn',
              displayName: 'Minh Owner',
              role: 'OWNER_ADMIN',
              active: true,
            },
            {
              id: 2,
              studioId: 10,
              loginId: 'co@favori.vn',
              displayName: 'Linh Co-Admin',
              role: 'CO_ADMIN',
              active: true,
            },
            {
              id: 3,
              studioId: 10,
              loginId: 'mia.staff',
              displayName: 'Mia Staff',
              role: 'STAFF',
              active: true,
            },
          ],
        }),
      }),
    );
    await page.route('**/api/rooms**', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(MOCK_ROOMS),
      }),
    );
    await page.route('**/api/operating-day/today', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(MOCK_OPERATING_DAY),
      }),
    );
    await page.route('**/api/studio/settings', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(MOCK_STUDIO_SETTINGS),
      }),
    );
    await page.route('**/api/task**', (route) => {
      if (!expireSession) {
        return route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify({ tags: [], assignableStaff: [], tasks: [], myDueTasks: [], hasMyDue: false, history: [] }),
        });
      }
      return route.fulfill({
        status: 401,
        contentType: 'application/json',
        body: JSON.stringify({ code: 'AUTH_REQUIRED', params: {}, message: 'Session expired' }),
      });
    });
    await page.route('**/api/state**', (route) => {
      if (!expireSession) {
        return route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify(MOCK_BOARD),
        });
      }
      // Once triggered, next poll returns 401 -> simulates expired session for a CO_ADMIN
      return route.fulfill({
        status: 401,
        contentType: 'application/json',
        body: JSON.stringify({ code: 'AUTH_REQUIRED', params: {}, message: 'Session expired' }),
      });
    });
    await page.route('**/api/board**', (route) => {
      if (!expireSession) {
        return route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify({
            unchanged: false,
            operatingDay: MOCK_OPERATING_DAY,
            rooms: MOCK_ROOMS.rooms,
            bookings: [],
            sessions: [],
            revision: 0,
            serverNow: MOCK_OPERATING_DAY.serverNow,
          }),
        });
      }
      return route.fulfill({
        status: 401,
        contentType: 'application/json',
        body: JSON.stringify({ code: 'AUTH_REQUIRED', params: {}, message: 'Session expired' }),
      });
    });

    await page.goto('/');
    await page.getByRole('button', { name: /EN — English/ }).click();
    await page.locator('nav:visible').getByRole('link', { name: 'Studio Admin' }).click();
    await page.getByRole('tab', { name: 'Team' }).click();
    await expect(page.getByText('Mia Staff', { exact: true })).toBeVisible();

    // Co-Admin must NOT have a Role dropdown allowing CO_ADMIN creation, and only Staff row has Reset/Delete buttons
    await expect(page.getByLabel('Role')).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Reset password' })).toHaveCount(1);
    await expect(page.getByRole('button', { name: 'Delete' })).toHaveCount(1);

    // Now expire the Co-Admin session and verify clean redirect back to Login with inline expired notice
    expireSession = true;
    await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible({ timeout: 8000 });
    await expect(page.locator('.inline-alert[role="alert"]')).toContainText('Your session has expired');
  });
});
