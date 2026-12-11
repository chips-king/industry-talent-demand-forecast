import { expect, type APIRequestContext, type Locator, type Page } from '@playwright/test';

export const E2E_ACCOUNTS = {
  admin: { accountKey: 'admin', password: process.env.E2E_PASSWORD || 'Admin@123456' },
  secadmin: { accountKey: 'secadmin', password: process.env.E2E_PASSWORD || 'Admin@123456' },
  auditor: { accountKey: 'auditor', password: process.env.E2E_PASSWORD || 'Admin@123456' },
  director: { accountKey: 'director', password: process.env.E2E_PASSWORD || 'Admin@123456' },
  teacher: { accountKey: 'teacher', password: process.env.E2E_PASSWORD || 'Admin@123456' },
  analyst: { accountKey: 'analyst', password: process.env.E2E_PASSWORD || 'Admin@123456' }
} as const;

export type RoleKey = keyof typeof E2E_ACCOUNTS;

export interface SessionPayload {
  userId: string;
  accountKey: string;
  displayName: string;
  roleCodes: string[];
  permissionCodes: string[];
  dataScopes: Array<{ scopeType: string; scopeKey: string }>;
  accessToken: string;
  expiresAt: string;
}

export interface ErrorMonitor {
  pageErrors: string[];
  serverErrors: string[];
  assertNoUnexpectedErrors: () => void;
}

export function attachErrorMonitor(page: Page): ErrorMonitor {
  const pageErrors: string[] = [];
  const serverErrors: string[] = [];

  page.on('pageerror', (err) => {
    const msg = String(err?.message || err);
    if (!msg.includes('ResizeObserver loop')) {
      pageErrors.push(msg);
    }
  });

  page.on('response', (resp) => {
    if (resp.status() >= 500) {
      serverErrors.push(`${resp.status()} ${resp.url()}`);
    }
  });

  return {
    pageErrors,
    serverErrors,
    assertNoUnexpectedErrors: () => {
      expect(pageErrors, `Unexpected page errors: ${pageErrors.join('; ')}`).toEqual([]);
      expect(serverErrors, `Unexpected 5xx responses: ${serverErrors.join('; ')}`).toEqual([]);
    }
  };
}

export async function loginViaUi(page: Page, accountKey: string, password: string): Promise<void> {
  await page.goto('/login');
  await page.getByTestId('login-account').fill(accountKey);
  await page.getByTestId('login-password').fill(password);
  await page.getByTestId('login-submit').click();
  await expect(page).not.toHaveURL(/\/login/);
}

/**
 * AuthStore stores SessionView in sessionStorage['talent_forecast_session'].
 * Injecting it via API login + same-origin sessionStorage bypasses redundant UI login steps
 * while preserving real JWT + Redis session validation on the gateway.
 */
export async function loginAsRole(
  page: Page,
  request: APIRequestContext,
  role: RoleKey,
  targetPath?: string
): Promise<SessionPayload> {
  const cred = E2E_ACCOUNTS[role];
  const resp = await request.post('/api/v1/auth/login', {
    data: { accountKey: cred.accountKey, password: cred.password }
  });
  expect(resp.ok(), `API login failed for ${role}: ${resp.status()}`).toBe(true);
  const session = (await resp.json()) as SessionPayload;

  await page.goto('/login');
  await page.evaluate((sess) => {
    sessionStorage.setItem('talent_forecast_session', JSON.stringify(sess));
  }, session);

  if (targetPath) {
    await page.goto(targetPath);
  } else {
    await page.goto('/');
  }
  await expect(page).not.toHaveURL(/\/login/);
  return session;
}

export async function logoutViaUi(page: Page): Promise<void> {
  await page.getByTestId('logout-btn').click();
  await expect(page).toHaveURL(/\/login/);
}

export async function openSidebarRoute(
  page: Page,
  groupTitle: string | null,
  itemTitle: string
): Promise<void> {
  if (groupTitle) {
    const subMenu = page.locator('.el-sub-menu').filter({
      has: page.locator('.el-sub-menu__title', { hasText: groupTitle })
    });
    const isOpened = await subMenu.evaluate((el) => el.classList.contains('is-opened'));
    if (!isOpened) {
      await subMenu.locator('> .el-sub-menu__title').click();
    }
  }
  await page.locator('.el-menu-item', { hasText: itemTitle }).click();
}

export async function selectElOption(
  page: Page,
  selectContainer: Locator,
  optionText: string | RegExp
): Promise<void> {
  const wrapper = selectContainer.locator('.el-select__wrapper').first();
  await wrapper.click();
  const visiblePopper = page.locator('.el-select__popper[aria-hidden="false"]').last();
  await expect(visiblePopper).toBeVisible();
  await visiblePopper.locator('.el-select-dropdown__item', { hasText: optionText }).first().click();
}

export async function getVisibleDialog(page: Page, titlePattern?: string | RegExp): Promise<Locator> {
  const dialogs = titlePattern
    ? page.locator('.el-dialog:visible').filter({ hasText: titlePattern })
    : page.locator('.el-dialog:visible');
  const target = dialogs.last();
  await expect(target).toBeVisible();
  return target;
}
