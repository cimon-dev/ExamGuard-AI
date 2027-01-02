package com.examguard.modules.attempts.service;

import com.examguard.modules.attempts.entity.ExamAttemptEntity;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Decides which attempts of a student count, for the attempt limit and in results and statistics. */
public final class CountedAttempts {

    private static final Set<String> SUBMITTED = Set.of("SUBMITTED", "AUTO_SUBMITTED");
    private static final Set<String> CANCELLED = Set.of("RESET", "VOIDED");

    private CountedAttempts() {}

    /** Attempts that use up the limit of the session. A reset attempt was replaced, so it does not. */
    public static long used(List<ExamAttemptEntity> attemptsOfOneStudent) {
        return attemptsOfOneStudent.stream().filter(a -> !"RESET".equals(a.getStatus())).count();
    }

    public static boolean isSubmitted(ExamAttemptEntity attempt) {
        return SUBMITTED.contains(attempt.getStatus());
    }

    /**
     * The newest submitted attempt of each student; without one, the newest that was not reset or voided.
     * So a granted retake replaces the earlier score only once it is handed in.
     */
    public static Map<UUID, ExamAttemptEntity> byStudent(List<ExamAttemptEntity> newestFirst) {
        Map<UUID, ExamAttemptEntity> counted = new LinkedHashMap<>();
        for (ExamAttemptEntity attempt : newestFirst) {
            if (CANCELLED.contains(attempt.getStatus())) continue;
            counted.merge(attempt.getStudentId(), attempt,
                    (newer, older) -> !isSubmitted(newer) && isSubmitted(older) ? older : newer);
        }
        return counted;
    }
}
