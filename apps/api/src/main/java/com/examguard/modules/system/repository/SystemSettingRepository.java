package com.examguard.modules.system.repository;

import com.examguard.modules.system.entity.SystemSettingEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SystemSettingRepository extends JpaRepository<SystemSettingEntity, String> {
    List<SystemSettingEntity> findAllByOrderByCategoryAscKeyAsc();
}

