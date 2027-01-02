import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Trend } from 'k6/metrics';

/**
 * ExamGuard AI — k6 Load Test (50+ Concurrent Students)
 * Simulates full exam lifecycle:
 *   setup() seeds 1 LIVE session + N student accounts
 *   default() per VU: login -> enter session -> start attempt -> 3x idempotent autosave
 *                     -> heartbeat -> proctoring events batch -> submit
 */

const BASE_URL = __ENV.BASE_URL || 'http://nginx';
const STUDENT_COUNT = Number(__ENV.STUDENT_COUNT || 50);

const autosaveDuration = new Trend('exam_autosave_duration', true);
const submitDuration = new Trend('exam_submit_duration', true);
const completedAttempts = new Counter('exam_completed_attempts');

export const options = {
  setupTimeout: '3m',
  scenarios: {
    concurrent_students: {
      executor: 'per-vu-iterations',
      vus: STUDENT_COUNT,
      iterations: 1,
      maxDuration: '3m',
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.02'],
    http_req_duration: ['p(95)<1500'],
    exam_autosave_duration: ['p(95)<800'],
    exam_submit_duration: ['p(95)<1500'],
  },
};

function jsonHeaders(token) {
  const h = { 'Content-Type': 'application/json' };
  if (token) h['Authorization'] = `Bearer ${token}`;
  return h;
}

export function setup() {
  const suffix = `${Date.now().toString().slice(-6)}`;
  const pass = 'LoadTest@123';
  const issuedPass = 'Issued@123';

  const adminRes = http.post(
    `${BASE_URL}/api/v1/auth/login`,
    JSON.stringify({ username: 'admin', password: __ENV.ADMIN_PASSWORD || 'Admin@123456', deviceFingerprint: 'k6-setup' }),
    { headers: jsonHeaders() },
  );
  check(adminRes, { 'setup admin login 200': (r) => r.status === 200 });
  const adminToken = adminRes.json('accessToken');
  const auth = { headers: jsonHeaders(adminToken) };

  const orgId = http.post(`${BASE_URL}/api/v1/organizations`, JSON.stringify({ code: `OK6-${suffix}`, name: `Org K6 ${suffix}` }), auth).json('id');
  const deptId = http.post(`${BASE_URL}/api/v1/departments`, JSON.stringify({ organizationId: orgId, code: `DK6-${suffix}`, name: `Dept K6 ${suffix}` }), auth).json('id');
  const subjectId = http.post(`${BASE_URL}/api/v1/subjects`, JSON.stringify({ departmentId: deptId, code: `SK6-${suffix}`, name: `Subj K6 ${suffix}`, credits: 3 }), auth).json('id');

  const policyId = http.post(
    `${BASE_URL}/api/v1/exam-policies`,
    JSON.stringify({
      name: `Load Test Policy ${suffix}`,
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
    }),
    auth,
  ).json('id');

  const questionIds = [];
  for (let i = 1; i <= 3; i++) {
    const qId = http.post(
      `${BASE_URL}/api/v1/questions`,
      JSON.stringify({
        subjectId,
        questionType: 'SINGLE_CHOICE',
        difficulty: 'MEDIUM',
        points: 3.33,
        contentText: `Câu ${i} kiểm tải ${suffix}: Kiến trúc ExamGuard AI sử dụng mô hình nào?`,
        options: [
          { labelText: 'Modular Monolith + AI Service độc lập', correct: true },
          { labelText: 'Peer-to-Peer không máy chủ', correct: false },
          { labelText: 'Chỉ xử lý phía trình duyệt', correct: false },
        ],
      }),
      auth,
    ).json('id');
    questionIds.push(qId);
  }

  const examId = http.post(
    `${BASE_URL}/api/v1/exams`,
    JSON.stringify({
      subjectId,
      code: `EXK6-${suffix}`,
      title: `Đề Kiểm Tải ${STUDENT_COUNT} Thí Sinh ${suffix}`,
      durationMinutes: 30,
      passingScore: 5.0,
      shuffleQuestions: true,
      shuffleOptions: true,
      variantCount: 2,
      policyId,
      questionItems: questionIds.map((id) => ({ questionId: id, points: 3.33 })),
    }),
    auth,
  ).json('id');

  const evId = http.post(
    `${BASE_URL}/api/v1/exams/${examId}/publish`,
    JSON.stringify({ reason: 'Phát hành đề kiểm tải k6' }),
    auth,
  ).json('activeVersion.id');

  const studentIds = [];
  const usernames = [];
  for (let i = 1; i <= STUDENT_COUNT; i++) {
    const uname = `svk6_${suffix}_${i}`;
    const uRes = http.post(
      `${BASE_URL}/api/v1/users`,
      JSON.stringify({
        username: uname,
        email: `${uname}@examguard.local`,
        fullName: `Thí sinh K6 #${i}`,
        studentOrStaffCode: `K6${suffix}${i}`,
        password: issuedPass,
        roleCodes: ['STUDENT'],
      }),
      auth,
    );
    if (uRes.status === 201) {
      studentIds.push(uRes.json('id'));
      usernames.push(uname);
      // A new account opens only after its owner has replaced the issued password.
      const first = http.post(
        `${BASE_URL}/api/v1/auth/login`,
        JSON.stringify({ username: uname, password: issuedPass, deviceFingerprint: 'k6-setup' }),
        { headers: jsonHeaders() },
      );
      http.post(
        `${BASE_URL}/api/v1/auth/change-password`,
        JSON.stringify({ currentPassword: issuedPass, newPassword: pass }),
        { headers: jsonHeaders(first.json('accessToken')) },
      );
    }
  }

  const now = Date.now();
  const sessionId = http.post(
    `${BASE_URL}/api/v1/sessions`,
    JSON.stringify({
      examVersionId: evId,
      code: `CAK6-${suffix}`,
      title: `Ca kiểm tải ${STUDENT_COUNT} thí sinh`,
      checkinOpenAt: new Date(now - 5 * 60_000).toISOString(),
      startsAt: new Date(now - 60_000).toISOString(),
      endsAt: new Date(now + 90 * 60_000).toISOString(),
      durationMinutes: 30,
      gracePeriodSeconds: 30,
      maxAttempts: 1,
      studentIds,
    }),
    auth,
  ).json('summary.id');

  for (const st of ['SCHEDULED', 'READY', 'LIVE']) {
    http.post(`${BASE_URL}/api/v1/sessions/${sessionId}/transition`, JSON.stringify({ targetStatus: st }), auth);
  }

  return { sessionId, usernames, pass };
}

export default function (data) {
  const idx = (__VU - 1) % data.usernames.length;
  const username = data.usernames[idx];
  const fp = `k6-vu-${__VU}`;

  // Stagger initial logins slightly to emulate realistic exam room check-in burst (0..3s)
  sleep(Math.random() * 2.5);

  const loginRes = http.post(
    `${BASE_URL}/api/v1/auth/login`,
    JSON.stringify({ username, password: data.pass, deviceFingerprint: fp }),
    { headers: jsonHeaders() },
  );
  const loginOk = check(loginRes, { 'student login 200': (r) => r.status === 200 });
  if (!loginOk) return;

  const token = loginRes.json('accessToken');
  const auth = { headers: jsonHeaders(token) };

  const enterRes = http.post(
    `${BASE_URL}/api/v1/sessions/${data.sessionId}/attempts/enter`,
    JSON.stringify({ deviceFingerprint: fp }),
    auth,
  );
  if (!check(enterRes, { 'enter session 200': (r) => r.status === 200 })) return;
  const attemptId = enterRes.json('attemptId');

  const startRes = http.post(
    `${BASE_URL}/api/v1/attempts/${attemptId}/start`,
    JSON.stringify({ deviceFingerprint: fp }),
    auth,
  );
  if (!check(startRes, { 'start attempt 200': (r) => r.status === 200 })) return;
  const questions = startRes.json('questions') || [];

  // Periodic autosave for each question
  for (let i = 0; i < questions.length; i++) {
    const q = questions[i];
    const optId = q.options[0].optionId;
    const saveRes = http.put(
      `${BASE_URL}/api/v1/attempts/${attemptId}/answers`,
      JSON.stringify({
        examVersionQuestionId: q.examVersionQuestionId,
        selectedOptionIds: [optId],
        idempotencyKey: `k6-${attemptId}-${i}`,
        clientSequence: i + 1,
      }),
      auth,
    );
    autosaveDuration.add(saveRes.timings.duration);
    check(saveRes, { 'autosave 200': (r) => r.status === 200 });
    sleep(0.4 + Math.random() * 0.4);
  }

  // Heartbeat + Proctoring Browser Event Batch
  const hbRes = http.post(`${BASE_URL}/api/v1/attempts/${attemptId}/heartbeat`, '{}', auth);
  check(hbRes, { 'heartbeat 200': (r) => r.status === 200 });

  const evRes = http.post(
    `${BASE_URL}/api/v1/proctoring/attempts/${attemptId}/events/batch`,
    JSON.stringify({
      events: [{ eventType: 'WINDOW_BLUR', sequenceNo: 1, durationMs: 1200 }],
    }),
    auth,
  );
  check(evRes, { 'proctoring batch 200': (r) => r.status === 200 });

  // Submit & check auto-scoring
  const subRes = http.post(`${BASE_URL}/api/v1/attempts/${attemptId}/submit`, JSON.stringify({ idempotencyKey: `sub-${attemptId}` }), auth);
  submitDuration.add(subRes.timings.duration);
  if (check(subRes, { 'submit 200': (r) => r.status === 200 })) {
    completedAttempts.add(1);
  }
}

