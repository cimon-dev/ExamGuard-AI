import { expect, test } from '@playwright/test';

const BASE_URL = process.env.E2E_BASE_URL ?? 'http://localhost';
const SCREENSHOT_DIR = process.env.E2E_SCREENSHOT_DIR;

// Minimal valid 1x1 PNG buffer
const TINY_PNG = Buffer.from(
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==',
  'base64',
);

test.describe('Phase 4 E2E — Question Bank, Blueprint Exam & Immutable Versioning', () => {
  test('teacher creates image question, generates blueprint exam, publishes v1, edits source, verifies v1 immutability and compares v1 vs v2', async ({
    page,
    request,
  }) => {
    const consoleErrors: string[] = [];
    page.on('console', (msg) => {
      if (msg.type() === 'error') consoleErrors.push(msg.text());
    });
    page.on('pageerror', (err) => consoleErrors.push(err.message));

    const suffix = `${Date.now().toString().slice(-6)}${Math.floor(Math.random() * 90 + 10)}`;
    const subjectCode = `SUBP4-${suffix}`;
    const subjectName = `An toàn mạng ${suffix}`;
    const examCode = `EX-${suffix}`;
    const q1Original = `Câu hỏi gốc E2E ${suffix}: Cổng HTTPS mặc định là gì?`;
    const q1Edited = `Câu hỏi ĐÃ SỬA SAU PHÁT HÀNH ${suffix}: Cổng TLS/HTTPS là gì?`;
    const q2Original = `Câu đúng sai E2E ${suffix}: AES-256 dùng khóa 256 bit.`;

    // Seed an isolated Subject via admin API so the test is deterministic and clean
    const loginRes = await request.post(`${BASE_URL}/api/v1/auth/login`, {
      data: { username: 'admin', password: 'Admin@123456', deviceFingerprint: 'pw-phase4' },
    });
    expect(loginRes.ok()).toBeTruthy();
    const { accessToken } = (await loginRes.json()) as { accessToken: string };
    const authHeaders = { Authorization: `Bearer ${accessToken}` };

    const orgRes = await request.post(`${BASE_URL}/api/v1/organizations`, {
      headers: authHeaders,
      data: { code: `ORGP4-${suffix}`, name: `Trường E2E ${suffix}` },
    });
    expect(orgRes.ok()).toBeTruthy();
    const orgId = ((await orgRes.json()) as { id: string }).id;

    const deptRes = await request.post(`${BASE_URL}/api/v1/departments`, {
      headers: authHeaders,
      data: { organizationId: orgId, code: `DEPTP4-${suffix}`, name: `Khoa CNTT ${suffix}` },
    });
    expect(deptRes.ok()).toBeTruthy();
    const deptId = ((await deptRes.json()) as { id: string }).id;

    const subjRes = await request.post(`${BASE_URL}/api/v1/subjects`, {
      headers: authHeaders,
      data: { departmentId: deptId, code: subjectCode, name: subjectName, credits: 3 },
    });
    expect(subjRes.ok()).toBeTruthy();
    const subjectId = ((await subjRes.json()) as { id: string }).id;

    // 1. Login via UI as Admin (has QUESTION_*, EXAM_* permissions)
    await page.setViewportSize({ width: 1440, height: 900 });
    await page.goto(`${BASE_URL}/login`, { waitUntil: 'networkidle' });
    await page.getByLabel('Tài khoản hoặc email').fill('admin');
    await page.getByLabel('Mật khẩu').fill('Admin@123456');
    await page.getByRole('button', { name: 'Đăng nhập' }).click();
    await expect(page).toHaveURL(/\/admin\/users/);

    // 2. Navigate to Ngân hàng câu hỏi
    await page.getByRole('link', { name: 'Ngân hàng câu hỏi' }).click();
    await expect(page).toHaveURL(/\/teacher\/questions/);
    await expect(page.getByRole('heading', { name: 'Ngân hàng câu hỏi' })).toBeVisible();

    // Filter to our fresh subject
    await page.getByLabel('Lọc theo môn học').selectOption(subjectId);

    // Create Question 1 (SINGLE_CHOICE + PNG image attachment)
    await page.getByRole('button', { name: 'Thêm câu hỏi' }).click();
    const drawer1 = page.getByRole('dialog');
    await drawer1.getByLabel('Môn học').selectOption(subjectId);
    await drawer1.getByLabel('Độ khó').selectOption('EASY');
    await drawer1.getByLabel('Nội dung câu hỏi').fill(q1Original);
    await drawer1.getByPlaceholder('Nội dung phương án A').fill('443');
    await drawer1.getByPlaceholder('Nội dung phương án B').fill('80');
    await drawer1.getByPlaceholder('Nội dung phương án C').fill('22');
    await drawer1.getByPlaceholder('Nội dung phương án D').fill('25');
    await drawer1.getByLabel('Giải thích đáp án (chỉ hiển thị cho giảng viên)').fill('Giải thích bí mật chỉ giảng viên thấy');
    await drawer1.locator('input[type="file"]').setInputFiles({
      name: 'https-diagram.png',
      mimeType: 'image/png',
      buffer: TINY_PNG,
    });
    await drawer1.getByRole('button', { name: 'Tạo câu hỏi' }).click();
    await expect(drawer1).toBeHidden();
    await expect(page.getByText(q1Original)).toBeVisible();
    await expect(page.getByText('1 ảnh')).toBeVisible();

    // Create Question 2 (TRUE_FALSE, MEDIUM)
    await page.getByRole('button', { name: 'Thêm câu hỏi' }).click();
    const drawer2 = page.getByRole('dialog');
    await drawer2.getByLabel('Môn học').selectOption(subjectId);
    await drawer2.getByLabel('Loại câu hỏi').selectOption('TRUE_FALSE');
    await drawer2.getByLabel('Độ khó').selectOption('MEDIUM');
    await drawer2.getByLabel('Nội dung câu hỏi').fill(q2Original);
    await drawer2.getByRole('button', { name: 'Tạo câu hỏi' }).click();
    await expect(drawer2).toBeHidden();
    await expect(page.getByText(q2Original)).toBeVisible();
    await expect(page.getByText('Tổng 2 mục')).toBeVisible();

    if (SCREENSHOT_DIR) {
      await page.screenshot({ path: `${SCREENSHOT_DIR}/phase4-questions-1440.png`, fullPage: true });
    }

    // Verify 0px border-radius on primary button & table
    const btnRadius = await page
      .getByRole('button', { name: 'Thêm câu hỏi' })
      .evaluate((el) => getComputedStyle(el).borderRadius);
    expect(btnRadius).toBe('0px');

    // 3. Navigate to Đề thi & Create Exam via Blueprint
    await page.getByRole('link', { name: 'Đề thi' }).click();
    await expect(page).toHaveURL(/\/teacher\/exams/);
    await page.getByRole('button', { name: 'Tạo đề thi' }).click();
    const examDrawer = page.getByRole('dialog');
    await examDrawer.getByLabel('Môn học').selectOption(subjectId);
    await examDrawer.getByLabel('Mã đề thi').fill(examCode);
    await examDrawer.getByLabel('Tiêu đề đề thi').fill(`Đề kiểm tra E2E ${suffix}`);
    await examDrawer.getByLabel('Thời lượng (phút)').fill('45');
    await examDrawer.getByLabel('Số mã đề (1–20)').fill('2');
    // Default blueprint rule already selects Mọi độ khó, count=2 -> picks both questions!
    await examDrawer.getByRole('button', { name: 'Tạo đề nháp' }).click();

    // Should navigate straight to /teacher/exams/:id
    await expect(page).toHaveURL(/\/teacher\/exams\/[0-9a-f-]+/);
    const examDetailUrl = page.url();
    await expect(page.getByText(q1Original)).toBeVisible();

    // 4. Student-Safe Preview: must NOT leak correct-answer marker or explanation
    await page.getByRole('button', { name: 'Xem trước thí sinh' }).click();
    const previewDialog = page.getByRole('dialog');
    await expect(previewDialog.getByText(q1Original)).toBeVisible();
    const previewText = await previewDialog.innerText();
    expect(previewText).not.toContain('Đáp án đúng');
    expect(previewText).not.toContain('Giải thích bí mật');
    await previewDialog.getByRole('button', { name: 'Đóng', exact: true }).click();

    // 5. Publish v1 -> freezes M01 and M02 (4-layer guard requires audit reason)
    await page.getByRole('button', { name: 'Phát hành v1' }).click();
    const publishDialog = page.getByRole('dialog');
    await publishDialog.getByLabel(/Lý do thực hiện/).fill('Chốt đề thi chính thức cho kỳ thi');
    await publishDialog.getByRole('button', { name: 'Xác nhận phát hành' }).click();
    await expect(page.getByText('Đã phát hành').first()).toBeVisible();
    await expect(page.getByLabel('Chọn mã đề')).toContainText('Mã M02');

    // 6. Edit source Question 1 AFTER Exam v1 is published
    await page.getByRole('link', { name: 'Ngân hàng câu hỏi' }).click();
    await page.getByLabel('Lọc theo môn học').selectOption(subjectId);
    const q1Row = page.locator('tr', { hasText: q1Original });
    await q1Row.getByRole('button', { name: 'Sửa' }).click();
    const editQDrawer = page.getByRole('dialog');
    await editQDrawer.getByLabel('Nội dung câu hỏi').fill(q1Edited);
    await editQDrawer.getByRole('button', { name: 'Lưu phiên bản mới' }).click();
    // The textarea already holds the new text, so wait for the save itself before leaving the page
    await expect(editQDrawer).toBeHidden();
    await expect(page.getByText(q1Edited)).toBeVisible();

    // 7. Return to Exam Detail -> verify v1 snapshot STILL holds q1Original (100% immutable!)
    await page.goto(examDetailUrl, { waitUntil: 'networkidle' });
    await expect(page.getByText(q1Original)).toBeVisible();
    expect(await page.locator('body').innerText()).not.toContain(q1Edited);

    // 8. Create v2 (refreshing from question bank) and compare v1 vs v2
    await page.getByRole('button', { name: 'Tạo phiên bản mới' }).click();
    const newVerDialog = page.getByRole('dialog');
    await newVerDialog.getByRole('button', { name: 'Tạo phiên bản nháp' }).click();
    await expect(page.getByText(q1Edited)).toBeVisible();

    await page.getByRole('tab', { name: /Phiên bản & So sánh/ }).click();
    await expect(page.getByText('Đã sửa', { exact: true })).toBeVisible();
    await expect(page.getByText('Đổi nội dung câu hỏi')).toBeVisible();

    if (SCREENSHOT_DIR) {
      await page.screenshot({ path: `${SCREENSHOT_DIR}/phase4-exam-detail-1440.png`, fullPage: true });
    }

    expect(consoleErrors).toEqual([]);
  });
});

