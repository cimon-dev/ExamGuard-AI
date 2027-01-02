import { expect, test } from '@playwright/test';
import { ISSUED_PASSWORD, setOwnPassword } from './accounts';

const BASE_URL = process.env.E2E_BASE_URL ?? 'http://localhost';
const SCREENSHOT_DIR = process.env.E2E_SCREENSHOT_DIR;

test.describe('Phase 5 E2E — Exam Sessions, ExamShell Offline Autosave, Reload Recovery & Scoring', () => {
  test('teacher opens session, student takes exam with offline pending queue + reconnect + F5 reload + submit + auto-scoring', async ({
    page,
    context,
    request,
  }) => {
    const consoleErrors: string[] = [];
    page.on('console', (msg) => {
      // Ignore intentional net::ERR_INTERNET_DISCONNECTED logged by browser while testing offline mode
      if (msg.type() === 'error' && !msg.text().includes('ERR_INTERNET_DISCONNECTED') && !msg.text().includes('Failed to load resource')) {
        consoleErrors.push(msg.text());
      }
    });
    page.on('pageerror', (err) => consoleErrors.push(err.message));

    const suffix = `${Date.now().toString().slice(-6)}${Math.floor(Math.random() * 90 + 10)}`;
    const studentUsername = `sv5_e2e_${suffix}`;
    const studentPassword = 'Student@123456';
    const sessionCode = `CA5-${suffix}`;

    // 1. Seed Subject, MANUAL_PUBLISH no-face policy, 2 Questions, Published Exam, Student, and LIVE Session via API
    const loginRes = await request.post(`${BASE_URL}/api/v1/auth/login`, {
      data: { username: 'admin', password: 'Admin@123456', deviceFingerprint: 'pw-phase5' },
    });
    expect(loginRes.ok()).toBeTruthy();
    const { accessToken: adminToken } = (await loginRes.json()) as { accessToken: string };
    const auth = { Authorization: `Bearer ${adminToken}` };

    const orgId = ((await (await request.post(`${BASE_URL}/api/v1/organizations`, {
      headers: auth,
      data: { code: `O5E-${suffix}`, name: `Trường P5 ${suffix}` },
    })).json()) as { id: string }).id;

    const deptId = ((await (await request.post(`${BASE_URL}/api/v1/departments`, {
      headers: auth,
      data: { organizationId: orgId, code: `D5E-${suffix}`, name: `Khoa P5 ${suffix}` },
    })).json()) as { id: string }).id;

    const subjectId = ((await (await request.post(`${BASE_URL}/api/v1/subjects`, {
      headers: auth,
      data: { departmentId: deptId, code: `S5E-${suffix}`, name: `Môn P5 ${suffix}`, credits: 3 },
    })).json()) as { id: string }).id;

    const studentId = ((await (await request.post(`${BASE_URL}/api/v1/users`, {
      headers: auth,
      data: {
        username: studentUsername,
        email: `${studentUsername}@examguard.local`,
        fullName: `Thí sinh E2E ${suffix}`,
        studentOrStaffCode: `SV5${suffix}`,
        password: ISSUED_PASSWORD,
        roleCodes: ['STUDENT'],
      },
    })).json()) as { id: string }).id;
    await setOwnPassword(request, BASE_URL, studentUsername, studentPassword);

    const policyId = ((await (await request.post(`${BASE_URL}/api/v1/exam-policies`, {
      headers: auth,
      data: {
        name: `Policy E2E P5 ${suffix}`,
        allowBackNavigation: true,
        allowReviewBeforeSubmit: true,
        requireFaceVerification: false,
        requireLiveness: false,
        enableContinuousAi: false,
        aiCheckIntervalSeconds: 45,
        enableBrowserMonitoring: true,
        requireFullscreen: false,
        allowReconnectResume: true,
        maxReconnectGraceSeconds: 300,
        autoSubmitOnTimeout: true,
        resultReleaseMode: 'MANUAL_PUBLISH',
        captureEvidenceOnAlert: false,
      },
    })).json()) as { id: string }).id;

    const q1Id = ((await (await request.post(`${BASE_URL}/api/v1/questions`, {
      headers: auth,
      data: {
        subjectId,
        questionType: 'SINGLE_CHOICE',
        difficulty: 'EASY',
        points: 5,
        contentText: `Câu 1 E2E ${suffix}: Giao thức bảo mật HTTPS chạy mặc định ở cổng nào?`,
        explanationText: 'Giải thích bí mật 1',
        options: [
          { labelText: '443', correct: true },
          { labelText: '80', correct: false },
          { labelText: '21', correct: false },
        ],
      },
    })).json()) as { id: string }).id;

    const q2Id = ((await (await request.post(`${BASE_URL}/api/v1/questions`, {
      headers: auth,
      data: {
        subjectId,
        questionType: 'TRUE_FALSE',
        difficulty: 'EASY',
        points: 5,
        contentText: `Câu 2 E2E ${suffix}: Mã hóa AES-256-GCM là mã hóa đối xứng có xác thực.`,
        explanationText: 'Giải thích bí mật 2',
        options: [
          { labelText: 'Đúng', correct: true },
          { labelText: 'Sai', correct: false },
        ],
      },
    })).json()) as { id: string }).id;

    const examId = ((await (await request.post(`${BASE_URL}/api/v1/exams`, {
      headers: auth,
      data: {
        subjectId,
        code: `EX5E-${suffix}`,
        title: `Đề thi Phase 5 E2E ${suffix}`,
        durationMinutes: 30,
        passingScore: 5,
        shuffleQuestions: false,
        shuffleOptions: false,
        variantCount: 1,
        policyId,
        questionItems: [
          { questionId: q1Id, points: 5 },
          { questionId: q2Id, points: 5 },
        ],
      },
    })).json()) as { id: string }).id;

    const pubExam = (await (await request.post(`${BASE_URL}/api/v1/exams/${examId}/publish`, {
      headers: auth,
      data: { reason: 'Phát hành cho E2E Phase 5' },
    })).json()) as { activeVersion: { id: string } };

    const now = Date.now();
    const sessDetail = (await (await request.post(`${BASE_URL}/api/v1/sessions`, {
      headers: auth,
      data: {
        examVersionId: pubExam.activeVersion.id,
        code: sessionCode,
        title: `Ca thi E2E ${suffix}`,
        checkinOpenAt: new Date(now - 300_000).toISOString(),
        startsAt: new Date(now - 60_000).toISOString(),
        endsAt: new Date(now + 3600_000).toISOString(),
        durationMinutes: 30,
        gracePeriodSeconds: 30,
        maxAttempts: 1,
        studentIds: [studentId],
      },
    })).json()) as { summary: { id: string } };
    const sessionId = sessDetail.summary.id;

    // 2. Teacher transitions DRAFT -> SCHEDULED -> READY -> LIVE via UI on /teacher/sessions
    await page.setViewportSize({ width: 1440, height: 900 });
    await page.goto(`${BASE_URL}/login`, { waitUntil: 'networkidle' });
    await page.getByLabel('Tài khoản hoặc email').fill('admin');
    await page.getByLabel('Mật khẩu').fill('Admin@123456');
    await page.getByRole('button', { name: 'Đăng nhập' }).click();
    await expect(page).toHaveURL(/\/admin\/users/);

    await page.getByRole('link', { name: 'Ca thi' }).click();
    await expect(page).toHaveURL(/\/teacher\/sessions/);
    const row = page.locator('tr', { hasText: sessionCode });
    await expect(row).toBeVisible();
    await row.getByRole('button', { name: 'Lên lịch' }).click();
    await expect(row.getByRole('button', { name: 'Mở check-in' })).toBeVisible();
    await row.getByRole('button', { name: 'Mở check-in' }).click();
    await expect(row.getByRole('button', { name: 'Mở ca thi' })).toBeVisible();
    await row.getByRole('button', { name: 'Mở ca thi' }).click();
    await expect(row.getByText('Đang diễn ra')).toBeVisible();

    // Logout admin
    await page.getByRole('button', { name: 'Đăng xuất' }).click();
    await expect(page).toHaveURL(/\/login/);

    // 3. Student logs in -> enters session -> lands inside ExamShell (NO admin sidebar!)
    await page.getByLabel('Tài khoản hoặc email').fill(studentUsername);
    await page.getByLabel('Mật khẩu').fill(studentPassword);
    await page.getByRole('button', { name: 'Đăng nhập' }).click();
    await expect(page).toHaveURL(/\/student\/sessions/);

    const stRow = page.locator('tr', { hasText: sessionCode });
    await expect(stRow).toBeVisible();
    await stRow.getByRole('button', { name: 'Vào thi' }).click();
    await page.getByRole('dialog').getByRole('button', { name: 'Bắt đầu làm bài' }).click();

    await expect(page).toHaveURL(/\/student\/attempts\/[0-9a-f-]+/);
    // Verify NO admin sidebar exists in ExamShell
    await expect(page.getByRole('navigation', { name: 'Điều hướng chính' })).toHaveCount(0);
    await expect(page.getByText(`Câu 1 E2E ${suffix}`)).toBeVisible();

    // 4. Select correct option on Q1 -> verify honest "Đã lưu lúc HH:mm:ss"
    await page.locator('label', { hasText: '443' }).click();
    await expect(page.getByText(/Đã lưu lúc \d{2}:\d{2}:\d{2}/)).toBeVisible({ timeout: 8000 });

    // Verify 0px radius on Submit button
    const submitRadius = await page
      .getByRole('button', { name: 'Nộp bài' })
      .evaluate((el) => getComputedStyle(el).borderRadius);
    expect(submitRadius).toBe('0px');

    if (SCREENSHOT_DIR) {
      await page.screenshot({ path: `${SCREENSHOT_DIR}/phase5-examshell-1440.png`, fullPage: true });
    }

    // 5. OFFLINE TEST: Cut network -> move to Q2 -> select answer -> see honest offline indicator, zero dev jargon
    await context.setOffline(true);
    await page.getByRole('button', { name: 'Câu tiếp' }).click();
    await expect(page.getByText(`Câu 2 E2E ${suffix}`)).toBeVisible();
    await page.locator('label', { hasText: 'Đúng' }).click();
    await expect(page.getByText('Mất kết nối mạng. Bài làm đang được lưu tạm và sẽ tự đồng bộ khi có mạng.')).toBeVisible();
    const offlineBody = await page.locator('body').innerText();
    expect(offlineBody).not.toContain('AxiosError');
    expect(offlineBody).not.toContain('ERR_NETWORK');

    // 6. RESTORE ONLINE: Network comes back -> automatic sync flushes pending queue -> "Đã lưu lúc ..."
    await context.setOffline(false);
    await expect(page.getByText(/Đã lưu lúc \d{2}:\d{2}:\d{2}/)).toBeVisible({ timeout: 10000 });

    // 7. F5 RELOAD: Reload page -> restores exact attempt & both saved answers (2/2)
    await page.reload({ waitUntil: 'networkidle' });
    await expect(page.getByText('2/2')).toBeVisible();

    // 8. Submit Exam -> Receipt page shows submitted, score hidden before publish
    await page.getByRole('button', { name: 'Nộp bài' }).click();
    await page.getByRole('dialog').getByRole('button', { name: 'Xác nhận nộp bài' }).click();
    await expect(page).toHaveURL(/\/student\/attempts\/[0-9a-f-]+\/receipt/);
    await expect(page.getByText('Đã nộp bài')).toBeVisible();
    await expect(page.getByText('Điểm số sẽ hiển thị sau khi giảng viên công bố.')).toBeVisible();

    // 9. Teacher views /teacher/results/:sessionId -> verifies 10 / 10 Đạt & publishes results
    await page.getByRole('button', { name: 'Đăng xuất' }).click();
    await page.getByLabel('Tài khoản hoặc email').fill('admin');
    await page.getByLabel('Mật khẩu').fill('Admin@123456');
    await page.getByRole('button', { name: 'Đăng nhập' }).click();
    await expect(page).toHaveURL(/\/admin\/users/);
    await page.goto(`${BASE_URL}/teacher/results/${sessionId}`, { waitUntil: 'networkidle' });
    await expect(page.getByText(`Thí sinh E2E ${suffix}`)).toBeVisible();
    await expect(page.getByText('10 / 10')).toBeVisible();

    await page.getByRole('button', { name: 'Công bố điểm' }).click();
    const pubDialog = page.getByRole('dialog');
    await pubDialog.getByLabel(/Lý do thực hiện/).fill('Hoàn tất đối soát và công bố điểm ca thi');
    await pubDialog.getByRole('button', { name: 'Xác nhận công bố' }).click();
    await expect(page.getByText('Đã công bố').first()).toBeVisible();

    if (SCREENSHOT_DIR) {
      await page.screenshot({ path: `${SCREENSHOT_DIR}/phase5-results-1440.png`, fullPage: true });
    }

    expect(consoleErrors).toEqual([]);
  });
});

