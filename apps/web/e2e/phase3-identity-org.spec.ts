import { expect, test } from '@playwright/test';

const BASE_URL = process.env.E2E_BASE_URL ?? 'http://localhost';
const SCREENSHOT_DIR = process.env.E2E_SCREENSHOT_DIR;

test.describe('Phase 3 E2E — Identity, RBAC, Organization & Audit (Live Docker Stack)', () => {
  test('full admin workflow, Vietnamese error handling, audit drawer, and student RBAC denial', async ({ page }) => {
    const suffix = Date.now().toString().slice(-6);
    const studentUser = `sv_e2e_${suffix}`;

    await page.setViewportSize({ width: 1440, height: 900 });
    await page.goto(BASE_URL, { waitUntil: 'networkidle' });

    // 1. Unauthenticated redirects to /login
    await expect(page).toHaveURL(/\/login/);
    await expect(page.getByRole('heading', { name: 'ExamGuard AI' })).toBeVisible();

    // 2. Wrong password displays concise Vietnamese error (NR-05: zero dev jargon)
    await page.getByLabel('Tài khoản hoặc email').fill('admin');
    await page.getByLabel('Mật khẩu').fill('WrongPassword999');
    await page.getByRole('button', { name: 'Đăng nhập' }).click();
    await expect(page.getByText('Tài khoản hoặc mật khẩu không đúng.')).toBeVisible();
    const loginText = await page.locator('body').innerText();
    expect(loginText).not.toContain('401');
    expect(loginText).not.toContain('AxiosError');

    if (SCREENSHOT_DIR) {
      await page.screenshot({ path: `${SCREENSHOT_DIR}/phase3-login-1440.png`, fullPage: true });
    }

    // 3. Valid Admin login
    await page.getByLabel('Mật khẩu').fill('Admin@123456');
    await page.getByRole('button', { name: 'Đăng nhập' }).click();
    await expect(page).toHaveURL(/\/admin\/users/);
    await expect(page.getByRole('heading', { name: 'Quản lý tài khoản' })).toBeVisible();

    // 4. Create a Student account via Drawer
    await page.getByRole('button', { name: 'Thêm tài khoản' }).click();
    const userDrawer = page.getByRole('dialog');
    await userDrawer.getByLabel('Tên đăng nhập').fill(studentUser);
    await userDrawer.getByLabel('Họ và tên').fill(`Sinh viên E2E ${suffix}`);
    await userDrawer.getByLabel('Email').fill(`${studentUser}@examguard.local`);
    await userDrawer.getByLabel('Mật khẩu khởi tạo').fill('Student@123');
    await userDrawer.getByLabel('Mã sinh viên / Cán bộ').fill(`SV${suffix}`);
    await userDrawer.getByRole('button', { name: 'Tạo tài khoản' }).click();

    await expect(page.getByRole('cell', { name: studentUser, exact: true })).toBeVisible();

    if (SCREENSHOT_DIR) {
      await page.screenshot({ path: `${SCREENSHOT_DIR}/phase3-users-1440.png`, fullPage: true });
    }

    // 5. Inspect Roles Matrix (confirm 4 roles & ADMIN lacks BIOMETRIC_RAW_READ)
    await page.getByRole('link', { name: 'Phân quyền' }).click();
    await expect(page).toHaveURL(/\/admin\/roles/);
    await expect(page.getByText('Quản trị viên', { exact: true })).toBeVisible();
    await expect(page.getByText('Giảng viên', { exact: true })).toBeVisible();
    await expect(page.getByText('Giám thị', { exact: true })).toBeVisible();
    await expect(page.getByText('Thí sinh', { exact: true })).toBeVisible();
    const bioCheckbox = page.locator('#perm-BIOMETRIC_RAW_READ');
    await expect(bioCheckbox).not.toBeChecked();

    // 6. Create an Organization in /admin/organization
    await page.getByRole('link', { name: 'Khoa / Môn / Lớp' }).click();
    await expect(page).toHaveURL(/\/admin\/organization/);
    await page.getByRole('button', { name: 'Thêm mới' }).click();
    const orgDrawer = page.getByRole('dialog');
    const orgCode = `ORG${suffix}`;
    await orgDrawer.getByLabel('Mã').fill(orgCode);
    await orgDrawer.getByLabel('Tên').fill(`Trường E2E ${suffix}`);
    await orgDrawer.getByRole('button', { name: 'Lưu' }).click();
    await expect(page.getByRole('cell', { name: orgCode, exact: true })).toBeVisible();

    // 7. Verify Audit Logs captured USER_CREATE and ORG_CREATE + Before/After Drawer
    await page.getByRole('link', { name: 'Nhật ký hệ thống' }).click();
    await expect(page).toHaveURL(/\/admin\/audit-logs/);
    await expect(page.getByRole('cell', { name: 'Tạo đơn vị' }).first()).toBeVisible();
    await page.getByRole('button', { name: 'Xem' }).first().click();
    await expect(page.getByText('Sau thay đổi')).toBeVisible();

    if (SCREENSHOT_DIR) {
      await page.screenshot({ path: `${SCREENSHOT_DIR}/phase3-audit-1440.png`, fullPage: true });
    }
    await page.keyboard.press('Escape');

    // 8. Logout & Login as Student -> confirm blocked from /admin/users
    await page.getByRole('button', { name: 'Đăng xuất' }).click();
    await expect(page).toHaveURL(/\/login/);

    await page.getByLabel('Tài khoản hoặc email').fill(studentUser);
    await page.getByLabel('Mật khẩu').fill('Student@123');
    await page.getByRole('button', { name: 'Đăng nhập' }).click();

    // The issued password has to be replaced before any page opens
    await expect(page).toHaveURL(/\/change-password/);
    await page.goto(`${BASE_URL}/student/sessions`, { waitUntil: 'networkidle' });
    await expect(page.getByRole('heading', { name: 'Đặt mật khẩu mới' })).toBeVisible();
    if (SCREENSHOT_DIR) {
      await page.screenshot({ path: `${SCREENSHOT_DIR}/phase3-first-password-1440.png`, fullPage: true });
    }
    await page.getByLabel('Mật khẩu hiện tại').fill('Student@123');
    await page.locator('#cp-new').fill('Rieng@123456');
    await page.getByLabel('Xác nhận mật khẩu mới').fill('Rieng@123456');
    await page.getByRole('button', { name: 'Cập nhật mật khẩu' }).click();
    await expect(page).toHaveURL(/\/student\/sessions|\/account/);

    await page.goto(`${BASE_URL}/admin/users`, { waitUntil: 'networkidle' });
    await expect(page.getByText('Bạn không có quyền truy cập mục này.')).toBeVisible();
  });
});

