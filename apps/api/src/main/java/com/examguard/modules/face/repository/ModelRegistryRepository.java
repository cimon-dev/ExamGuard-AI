package com.examguard.modules.face.repository;

import com.examguard.modules.face.entity.ModelRegistryEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ModelRegistryRepository extends JpaRepository<ModelRegistryEntity, UUID> {
    Optional<ModelRegistryEntity> findByModelNameAndModelVersion(String modelName, String modelVersion);
    Optional<ModelRegistryEntity> findFirstByTaskTypeAndActiveTrueOrderByRegisteredAtDesc(String taskType);
}
