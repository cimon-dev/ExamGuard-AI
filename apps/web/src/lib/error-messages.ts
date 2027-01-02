import axios from 'axios';

export interface ApiFieldError {
  field: string;
  code: string;
}

export interface ApiErrorPayload {
  code?: string;
  traceId?: string;
  timestamp?: string;
  fieldErrors?: ApiFieldError[];
}

export interface AppUserError {
  code: string;
  message: string;
  traceId?: string;
  fieldErrors: Record<string, string>;
  httpStatus?: number;
}

/**
 * Centralized Vietnamese User-Facing Error Map (NR-05).
 * NEVER expose raw HTTP status text, Java/Python class names, stack traces, or AxiosError strings.
 */
export const ERROR_MESSAGE_MAP: Readonly<Record<string, string>> = {
  AUTH_INVALID_CREDENTIALS: 'Tài khoản hoặc mật khẩu không đúng.',
  AUTH_ACCOUNT_LOCKED: 'Tài khoản tạm khóa do đăng nhập sai nhiều lần. Vui lòng thử lại sau ít phút.',
  AUTH_ACCOUNT_DISABLED: 'Tài khoản đã bị vô hiệu hóa. Vui lòng liên hệ quản trị viên.',
  AUTH_SESSION_EXPIRED: 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại để tiếp tục.',
  ACCESS_DENIED: 'Bạn không có quyền thực hiện thao tác này.',
  RESOURCE_NOT_FOUND: 'Không tìm thấy dữ liệu yêu cầu.',
  DUPLICATE_RESOURCE: 'Dữ liệu này đã tồn tại trong hệ thống.',
  PASSWORD_POLICY_FAILED: 'Mật khẩu cần tối thiểu 8 ký tự.',
  PASSWORD_UNCHANGED: 'Mật khẩu mới phải khác mật khẩu hiện tại.',
  PASSWORD_CHANGE_REQUIRED: 'Bạn cần thay mật khẩu được cấp trước khi tiếp tục.',
  INVALID_RESET_TOKEN: 'Liên kết đặt lại mật khẩu không hợp lệ hoặc đã hết hạn.',
  CANNOT_DISABLE_SELF: 'Không thể tự vô hiệu hóa tài khoản đang đăng nhập.',
  ENTITY_IN_USE: 'Dữ liệu đang được sử dụng, không thể thay đổi theo cách này.',
  INVALID_IMPORT_FILE: 'Tệp tải lên không đúng định dạng CSV/Excel hoặc bị rỗng.',
  INVALID_FILE_TYPE: 'Định dạng tệp không hợp lệ. Chỉ chấp nhận ảnh PNG, JPEG hoặc WebP.',
  FILE_TOO_LARGE: 'Dung lượng tệp vượt quá giới hạn cho phép (tối đa 5MB).',
  INSUFFICIENT_QUESTIONS: 'Ngân hàng câu hỏi không đủ số câu phù hợp với khung đề đã chọn.',
  EXAM_DRAFT_ALREADY_EXISTS: 'Đề thi này đã có một phiên bản nháp đang chỉnh sửa.',
  RATE_LIMITED: 'Bạn thao tác quá nhanh. Vui lòng chờ một lát rồi thử lại.',
  NETWORK_OFFLINE: 'Mất kết nối mạng. Bài làm đang được lưu tạm và sẽ tự đồng bộ khi có mạng.',
  REQUEST_TIMEOUT: 'Kết nối chậm, yêu cầu chưa hoàn tất. Vui lòng thử lại.',
  VALIDATION_FAILED: 'Thông tin gửi lên chưa hợp lệ. Vui lòng kiểm tra lại.',
  QUESTION_IN_USE: 'Câu hỏi đang thuộc đề thi đã phát hành, không thể xóa trực tiếp.',
  EXAM_ALREADY_PUBLISHED: 'Đề thi đã phát hành không thể sửa trực tiếp. Hãy tạo phiên bản mới.',
  EXAM_VERSION_NOT_PUBLISHED: 'Chỉ được tạo ca thi từ phiên bản đề đã phát hành.',
  INVALID_STATE_TRANSITION: 'Thao tác không hợp lệ ở trạng thái hiện tại. Vui lòng tải lại trang.',
  RESULT_NOT_PUBLISHED: 'Kết quả bài thi chưa được giảng viên công bố.',
  SESSION_NOT_OPEN: 'Ca thi chưa mở hoặc đã kết thúc.',
  SESSION_CHECKIN_NOT_OPEN: 'Ca thi chưa đến giờ check-in. Vui lòng quay lại đúng giờ.',
  SESSION_NOT_STARTED: 'Chưa đến giờ làm bài. Vui lòng chờ đến giờ bắt đầu của ca thi.',
  SESSION_ACCESS_LOCKED: 'Giám thị đang tạm khóa quyền vào ca thi của bạn. Vui lòng liên hệ giám thị.',
  STUDENT_NOT_IN_SESSION: 'Bạn không có trong danh sách thí sinh của ca thi này.',
  ATTEMPT_ALREADY_SUBMITTED: 'Bài thi đã được nộp và không thể chỉnh sửa thêm.',
  ATTEMPT_TIME_EXPIRED: 'Đã hết thời gian làm bài. Hệ thống đang hoàn tất nộp bài của bạn.',
  ATTEMPT_PAUSED: 'Bài thi đang tạm dừng theo yêu cầu của giám thị.',
  ATTEMPT_VOIDED: 'Lượt thi này đã bị hủy hiệu lực. Vui lòng kiểm tra thông báo từ giảng viên.',
  ANSWER_SYNC_CONFLICT: 'Phát hiện xung đột đồng bộ bài làm. Hệ thống đã ghi nhận để giảng viên hỗ trợ.',
  FACE_CONSENT_REQUIRED: 'Bạn cần xác nhận đồng ý sử dụng dữ liệu khuôn mặt trước khi tiếp tục.',
  FACE_PROFILE_REQUIRED: 'Bạn chưa đăng ký khuôn mặt mẫu. Vui lòng đăng ký khuôn mặt trước khi xác thực.',
  FACE_PROFILE_LOCKED_DURING_EXAM: 'Không thể đổi khuôn mặt mẫu khi đang làm bài thi.',
  FACE_LOW_QUALITY: 'Hình ảnh chưa rõ khuôn mặt. Hãy ngồi chính diện, đủ sáng và thử lại.',
  FACE_MULTIPLE_DETECTED: 'Phát hiện nhiều hơn một khuôn mặt trong khung hình. Vui lòng chỉ để mình bạn trước camera.',
  FACE_NOT_DETECTED: 'Không tìm thấy khuôn mặt. Vui lòng nhìn thẳng vào camera.',
  LIVENESS_FAILED: 'Chưa xác nhận được cử động theo yêu cầu. Vui lòng làm chậm theo hướng dẫn và thử lại.',
  FACE_NOT_MATCHED: 'Khuôn mặt chưa khớp với dữ liệu đã đăng ký. Vui lòng thử lại hoặc báo giám thị.',
  CHALLENGE_INVALID_OR_EXPIRED: 'Phiên thử thách xác thực đã hết hạn hoặc đã sử dụng. Vui lòng tải thử thách mới.',
  FACE_VERIFICATION_REQUIRED: 'Bạn cần hoàn tất xác thực khuôn mặt trước khi bắt đầu làm bài.',
  AI_SERVICE_UNAVAILABLE: 'Hệ thống xác thực khuôn mặt tạm gián đoạn. Vui lòng thử lại hoặc chờ giám thị xác nhận.',
  EVIDENCE_LINK_EXPIRED: 'Liên kết xem ảnh đã hết hạn. Vui lòng tải lại để xem.',
  CONFLICT_CONCURRENT_UPDATE: 'Dữ liệu vừa được cập nhật bởi thao tác khác. Vui lòng tải lại trang.',
  METHOD_NOT_ALLOWED: 'Thao tác này không được hỗ trợ. Vui lòng tải lại trang.',
  UNSUPPORTED_MEDIA_TYPE: 'Hệ thống không đọc được dữ liệu gửi lên. Vui lòng tải lại trang.',
  INTERNAL_ERROR: 'Hệ thống đang bận. Vui lòng thử lại sau ít phút.',
};

const FIELD_ERROR_MESSAGE_MAP: Readonly<Record<string, string>> = {
  REQUIRED: 'Thông tin bắt buộc.',
  INVALID_VALUE: 'Giá trị không hợp lệ.',
  VALUE_OUT_OF_RANGE: 'Giá trị nằm ngoài phạm vi cho phép.',
  TOO_SHORT: 'Nội dung quá ngắn.',
  TOO_LONG: 'Nội dung vượt quá độ dài cho phép.',
  DUPLICATE: 'Giá trị này đã tồn tại.',
};

export function getUserErrorMessage(code?: string | null): string {
  if (!code) return ERROR_MESSAGE_MAP.INTERNAL_ERROR!;
  return ERROR_MESSAGE_MAP[code] ?? ERROR_MESSAGE_MAP.INTERNAL_ERROR!;
}

export function getFieldErrorMessage(code?: string | null): string {
  if (!code) return FIELD_ERROR_MESSAGE_MAP.INVALID_VALUE!;
  return FIELD_ERROR_MESSAGE_MAP[code] ?? FIELD_ERROR_MESSAGE_MAP.INVALID_VALUE!;
}

export function isAppUserError(value: unknown): value is AppUserError {
  return (
    typeof value === 'object' &&
    value !== null &&
    'code' in value &&
    'message' in value &&
    'fieldErrors' in value
  );
}

/**
 * Converts any unknown thrown error (AxiosError, TypeError, offline, timeout, HTTP 500)
 * into a safe Vietnamese AppUserError with zero developer details exposed.
 */
export function extractUserError(error: unknown): AppUserError {
  if (isAppUserError(error)) {
    return error;
  }

  if (typeof navigator !== 'undefined' && navigator.onLine === false) {
    return {
      code: 'NETWORK_OFFLINE',
      message: getUserErrorMessage('NETWORK_OFFLINE'),
      fieldErrors: {},
    };
  }

  if (axios.isAxiosError(error)) {
    if (error.code === 'ECONNABORTED' || error.code === 'ETIMEDOUT') {
      return {
        code: 'REQUEST_TIMEOUT',
        message: getUserErrorMessage('REQUEST_TIMEOUT'),
        fieldErrors: {},
      };
    }

    if (!error.response) {
      return {
        code: 'NETWORK_OFFLINE',
        message: getUserErrorMessage('NETWORK_OFFLINE'),
        fieldErrors: {},
      };
    }

    const status = error.response.status;
    const data = error.response.data as ApiErrorPayload | undefined;
    const rawCode = typeof data?.code === 'string' ? data.code : undefined;

    let resolvedCode = rawCode;
    if (!resolvedCode) {
      if (status === 401) resolvedCode = 'AUTH_SESSION_EXPIRED';
      else if (status === 403) resolvedCode = 'ACCESS_DENIED';
      else if (status === 404) resolvedCode = 'RESOURCE_NOT_FOUND';
      else if (status === 409) resolvedCode = 'CONFLICT_CONCURRENT_UPDATE';
      else if (status === 413) resolvedCode = 'FILE_TOO_LARGE';
      else if (status === 423) resolvedCode = 'AUTH_ACCOUNT_LOCKED';
      else if (status === 429) resolvedCode = 'RATE_LIMITED';
      else if (status === 400) resolvedCode = 'VALIDATION_FAILED';
      else if (status === 503) resolvedCode = 'AI_SERVICE_UNAVAILABLE';
      else resolvedCode = 'INTERNAL_ERROR';
    }

    const fieldErrors: Record<string, string> = {};
    if (Array.isArray(data?.fieldErrors)) {
      for (const item of data.fieldErrors) {
        if (item && typeof item.field === 'string') {
          fieldErrors[item.field] = getFieldErrorMessage(item.code);
        }
      }
    }

    return {
      code: resolvedCode,
      message: getUserErrorMessage(resolvedCode),
      traceId: typeof data?.traceId === 'string' ? data.traceId : undefined,
      fieldErrors,
      httpStatus: status,
    };
  }

  return {
    code: 'INTERNAL_ERROR',
    message: getUserErrorMessage('INTERNAL_ERROR'),
    fieldErrors: {},
  };
}

