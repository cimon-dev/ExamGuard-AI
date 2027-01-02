package com.examguard.modules.system.service;

import com.examguard.modules.system.repository.SystemSettingRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Reads the values an administrator set on the settings page. Their ranges are checked when they are saved. */
@Component
public class SystemSettingReader {

    private static final Logger log = LoggerFactory.getLogger(SystemSettingReader.class);

    private final SystemSettingRepository settingRepository;

    public SystemSettingReader(SystemSettingRepository settingRepository) {
        this.settingRepository = settingRepository;
    }

    public int getInt(String key, int fallback) {
        return settingRepository.findById(key)
                .map(setting -> parseInt(key, setting.getValueJson(), fallback))
                .orElse(fallback);
    }

    /** The settings page may have stored the number as JSON text, for example "5" with its quotes. */
    private static int parseInt(String key, String json, int fallback) {
        try {
            return Integer.parseInt(json.replace("\"", "").trim());
        } catch (NumberFormatException ex) {
            log.warn("Setting {} is not a whole number, using {}", key, fallback);
            return fallback;
        }
    }
}
