package com.barberapp.repository;

import java.util.Optional;

import com.barberapp.model.Settings;

public class InMemorySettingsRepository implements SettingsRepository {

    private volatile Settings settings;

    @Override
    public Optional<Settings> load() {
        return Optional.ofNullable(settings);
    }

    @Override
    public void save(Settings settings) {
        this.settings = settings;
    }
}
