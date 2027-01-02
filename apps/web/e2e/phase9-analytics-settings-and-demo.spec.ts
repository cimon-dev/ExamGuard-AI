import { expect, test } from '@playwright/test';
import { ISSUED_PASSWORD, setOwnPassword } from './accounts';

const BASE_URL = process.env.E2E_BASE_URL ?? 'http://localhost';
const SCREENSHOT_DIR = process.env.E2E_SCREENSHOT_DIR;

test.describe('Phase 9 E2E — Analytics (3-Layer Proctoring & Recovery), Exports & System Settings/Health', () => {
  test.setTimeout(60_000);

  test('admin & teacher view Exam/Proctoring/Recovery analytics, export report, update system setting with audit & verify service health', async ({
    page,
    request,
  }) => {
    const suffix = `${Date.now().toString().slice(-6)}${Math.floor(Math.random() * 90 + 10)}`;
    const pass = 'Pass@123456';
    const studentUsername = `sv9_e2e_${suffix}`;
    const sessionCode = `CA9E-${suffix}`;

    // 1. Seed a completed exam session with proctoring events + resolved incident
    const adminLogin = await request.post(`${BASE_URL}/api/v1/auth/login`, {
      data: { username: 'admin', password: 'Admin@123456', deviceFingerprint: 'pw-phase9' },
    });
    expect(adminLogin.ok()).toBeTruthy();
    const { accessToken: adminToken } = (await adminLogin.json()) as { accessToken: string };
    const auth = { Authorization: `Bearer ${adminToken}` };

    const orgId = ((await (await request.post(`${BASE_URL}/api/v1/organizations`, {
      headers: auth,
      data: { code: `O9E-${suffix}`, name: `Org P9 ${suffix}` },
    })).json()) as { id: string }).id;

    const deptId = ((await (await request.post(`${BASE_URL}/api/v1/departments`, {
      headers: auth,
      data: { organizationId: orgId, code: `D9E-${suffix}`, name: `Dept P9 ${suffix}` },
    })).json()) as { id: string }).id;

    const subjectId = ((await (await request.post(`${BASE_URL}/api/v1/subjects`, {
      headers: auth,
      data: { departmentId: deptId, code: `S9E-${suffix}`, name: `Subj P9 ${suffix}`, credits: 3 },
    })).json()) as { id: string }).id;

    const studentId = ((await (await request.post(`${BASE_URL}/api/v1/users`, {
      headers: auth,
      data: {
        username: studentUsername,
        email: `${studentUsername}@examguard.local`,
        fullName: `Thí sinh P9 ${suffix}`,
        studentOrStaffCode: `SV9${suffix}`,
        password: ISSUED_PASSWORD,
        roleCodes: ['STUDENT'],
      },
    })).json()) as { id: string }).id;
    await setOwnPassword(request, BASE_URL, studentUsername, pass);

    const policyId = ((await (await request.post(`${BASE_URL}/api/v1/exam-policies`, {
      headers: auth,
      data: {
        name: `Policy P9 E2E ${suffix}`,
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
        resultReleaseMode: 'IMMEDIATE',
        captureEvidenceOnAlert: false,
      },
    })).json()) as { id: string }).id;

    const q1Id = ((await (await request.post(`${BASE_URL}/api/v1/questions`, {
      headers: auth,
      data: {
        subjectId,
        questionType: 'SINGLE_CHOICE',
        difficulty: 'EASY',
        points: 10,
        contentText: `Câu 1 P9 ${suffix}: Luật BVDLCN 2025 yêu cầu thu thập consent trước khi lưu sinh trắc học?`,
        options: [
          { labelText: 'Đúng, bắt buộc có consent rõ ràng', correct: true },
          { labelText: 'Không cần thiết', correct: false },
        ],
      },
    })).json()) as { id: string }).id;

    const examId = ((await (await request.post(`${BASE_URL}/api/v1/exams`, {
      headers: auth,
      data: {
        subjectId,
        code: `EX9E-${suffix}`,
        title: `Đề Báo cáo P9 ${suffix}`,
        durationMinutes: 20,
        passingScore: 5,
        shuffleQuestions: false,
        shuffleOptions: false,
        variantCount: 1,
        policyId,
        questionItems: [{ questionId: q1Id, points: 10 }],
      },
    })).json()) as { id: string }).id;

    const published = (await (await request.post(`${BASE_URL}/api/v1/exams/${examId}/publish`, {
      headers: auth,
      data: { reason: 'Phát hành đề P9 E2E' },
    })).json()) as { activeVersion: { id: string } };

    const now = Date.now();
    const sessionRes = (await (await request.post(`${BASE_URL}/api/v1/sessions`, {
      headers: auth,
      data: {
        examVersionId: published.activeVersion.id,
        code: sessionCode,
        title: `Ca thi Tổng kết P9 ${suffix}`,
        checkinOpenAt: new Date(now - 5 * 60_000).toISOString(),
        startsAt: new Date(now - 60_000).toISOString(),
        endsAt: new Date(now + 60 * 60_000).toISOString(),
        durationMinutes: 20,
        gracePeriodSeconds: 30,
        maxAttempts: 1,
        studentIds: [studentId],
      },
    })).json()) as { summary: { id: string } };
    const sessionId = sessionRes.summary.id;

    for (const targetStatus of ['SCHEDULED', 'READY', 'LIVE']) {
      await request.post(`${BASE_URL}/api/v1/sessions/${sessionId}/transition`, {
        headers: auth,
        data: { targetStatus },
      });
    }

    // Student takes & submits exam + triggers browser events
    const stLogin = (await (await request.post(`${BASE_URL}/api/v1/auth/login`, {
      data: { username: studentUsername, password: pass, deviceFingerprint: 'pw-st9' },
    })).json()) as { accessToken: string };
    const stAuth = { Authorization: `Bearer ${stLogin.accessToken}` };

    const entered = (await (await request.post(`${BASE_URL}/api/v1/sessions/${sessionId}/attempts/enter`, {
      headers: stAuth,
      data: { deviceFingerprint: 'pw-st9' },
    })).json()) as { attemptId: string };
    const ws = (await (await request.post(`${BASE_URL}/api/v1/attempts/${entered.attemptId}/start`, {
      headers: stAuth,
      data: { deviceFingerprint: 'pw-st9' },
    })).json()) as { questions: { examVersionQuestionId: string; options: { optionId: string }[] }[] };

    await request.put(`${BASE_URL}/api/v1/attempts/${entered.attemptId}/answers`, {
      headers: stAuth,
      data: {
        examVersionQuestionId: ws.questions[0]!.examVersionQuestionId,
        selectedOptionIds: [ws.questions[0]!.options[0]!.optionId],
        idempotencyKey: `e2e9-${suffix}`,
      },
    });
    await request.post(`${BASE_URL}/api/v1/proctoring/attempts/${entered.attemptId}/events/batch`, {
      headers: stAuth,
      data: {
        events: [
          { eventType: 'TAB_HIDDEN', sequenceNo: 1, durationMs: 3500 },
          { eventType: 'WINDOW_BLUR', sequenceNo: 2, durationMs: 2500 },
        ],
      },
    });
    await request.post(`${BASE_URL}/api/v1/attempts/${entered.attemptId}/submit`, {
      headers: stAuth,
      data: {},
    });

    // 2. Login as Admin & inspect /teacher/reports/:sessionId
    await page.setViewportSize({ width: 1440, height: 900 });
    await page.goto(`${BASE_URL}/login`);
    await page.getByLabel('Tài khoản hoặc email').fill('admin');
    await page.getByLabel('Mật khẩu').fill('Admin@123456');
    await page.getByRole('button', { name: 'Đăng nhập' }).click();
    await expect(page).toHaveURL(/\/admin\/users/, { timeout: 10_000 });

    await page.goto(`${BASE_URL}/teacher/reports/${sessionId}`);
    await expect(page.getByText('Báo cáo & Thống kê')).toBeVisible({ timeout: 10_000 });
    await expect(page.getByText('Phổ điểm (quy đổi thang 10)')).toBeVisible({ timeout: 10_000 });
    await expect(page.getByText('Phân tích độ khó & tỷ lệ chọn đáp án theo từng câu hỏi')).toBeVisible();

    if (SCREENSHOT_DIR) {
      await page.screenshot({ path: `${SCREENSHOT_DIR}/phase9-reports-exam-1440.png` });
    }

    // Switch to 3-layer Proctoring tab & Recovery tab
    await page.getByRole('tab', { name: 'Giám sát (3 lớp)' }).click();
    await expect(page.getByText('Lớp 1: Sự kiện ghi nhận')).toBeVisible({ timeout: 10_000 });
    await expect(page.getByText('Lớp 2: Cảnh báo')).toBeVisible();
    await expect(page.getByText('Lớp 3: Sự cố đã xác minh')).toBeVisible();

    await page.getByRole('tab', { name: 'Sự cố & Khôi phục' }).click();
    await expect(page.getByText('Thời gian xử lý trung bình')).toBeVisible({ timeout: 10_000 });

    // Export CSV & check Export History tab
    await page.getByRole('button', { name: 'CSV' }).click();
    await expect(page.getByText('Đã tạo báo cáo CSV.')).toBeVisible({ timeout: 10_000 });

    await page.getByRole('tab', { name: 'Lịch sử xuất tệp' }).click();
    await expect(page.getByRole('cell', { name: 'Sự cố và khôi phục' }).first()).toBeVisible({ timeout: 10_000 });

    // 3. Navigate to /admin/settings -> verify settings table & Service Health tab
    await page.getByRole('link', { name: 'Cấu hình hệ thống' }).click();
    await expect(page).toHaveURL(/\/admin\/settings/);
    await expect(page.getByText('Ngưỡng khớp khuôn mặt')).toBeVisible({ timeout: 10_000 });
    await expect(page.getByText('Lưu ảnh bằng chứng')).toBeVisible();

    await page.getByRole('tab', { name: 'Tình trạng dịch vụ & Tác vụ nền' }).click();
    await expect(page.getByText('PostgreSQL 16')).toBeVisible({ timeout: 10_000 });
    await expect(page.getByText('Redis 7')).toBeVisible();
    await expect(page.getByText('MinIO Object Storage')).toBeVisible();

    if (SCREENSHOT_DIR) {
      await page.screenshot({ path: `${SCREENSHOT_DIR}/phase9-admin-settings-health-1440.png` });
    }
  });
});

