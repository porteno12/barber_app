package com.barberapp.repository;

import java.util.Optional;

import com.barberapp.model.Settings;

public interface SettingsRepository {

    /** Empty when nothing has been saved yet. */
    Optional<Settings> load();

    void save(Settings settings);
}
