package com.examguard.modules.scoring.repository;

import com.examguard.modules.scoring.entity.ResultRevisionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ResultRevisionRepository extends JpaRepository<ResultRevisionEntity, UUID> {
    List<ResultRevisionEntity> findByResultIdOrderByRevisionNoDesc(UUID resultId);
}

