package com.examguard.modules.reports.repository;

import com.examguard.modules.reports.entity.ReportExportEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ReportExportRepository extends JpaRepository<ReportExportEntity, UUID> {
    List<ReportExportEntity> findTop30ByRequestedByOrderByCreatedAtDesc(UUID requestedBy);
    List<ReportExportEntity> findTop30ByOrderByCreatedAtDesc();
}

