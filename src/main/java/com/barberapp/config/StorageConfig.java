package com.barberapp.config;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.barberapp.repository.AppointmentRepository;
import com.barberapp.repository.FirebaseAppointmentRepository;
import com.barberapp.repository.FirebaseSettingsRepository;
import com.barberapp.repository.InMemoryAppointmentRepository;
import com.barberapp.repository.InMemorySettingsRepository;
import com.barberapp.repository.SettingsRepository;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.database.FirebaseDatabase;

/**
 * Chooses where data lives. {@code app.storage}: {@code firebase}, {@code memory}, or {@code auto}
 * (Firebase when the key path and database URL are both set, otherwise memory).
 */
@Configuration
public class StorageConfig {

    private static final Logger log = LoggerFactory.getLogger(StorageConfig.class);

    private final AppProperties props;
    private FirebaseDatabase database;

    public StorageConfig(AppProperties props) {
        this.props = props;
    }

    @Bean
    public Clock clock() {
        return Clock.system(props.timezone());
    }

    @Bean
    public AppointmentRepository appointmentRepository() {
        return useFirebase() ? new FirebaseAppointmentRepository(database()) : new InMemoryAppointmentRepository();
    }

    @Bean
    public SettingsRepository settingsRepository() {
        return useFirebase() ? new FirebaseSettingsRepository(database()) : new InMemorySettingsRepository();
    }

    private boolean useFirebase() {
        return switch (props.storage().trim().toLowerCase()) {
            case "firebase" -> {
                if (!props.firebase().configured()) {
                    throw new IllegalStateException("app.storage=firebase needs app.firebase.credentials-path "
                            + "and app.firebase.database-url (or FIREBASE_CREDENTIALS and FIREBASE_DATABASE_URL)");
                }
                yield true;
            }
            case "memory" -> false;
            default -> props.firebase().configured();
        };
    }

    private synchronized FirebaseDatabase database() {
        if (database == null) {
            try (InputStream key = new FileInputStream(props.firebase().credentialsPath())) {
                FirebaseOptions options = FirebaseOptions.builder()
                        .setCredentials(GoogleCredentials.fromStream(key))
                        .setDatabaseUrl(props.firebase().databaseUrl())
                        .build();
                FirebaseApp app = FirebaseApp.getApps().isEmpty()
                        ? FirebaseApp.initializeApp(options)
                        : FirebaseApp.getInstance();
                database = FirebaseDatabase.getInstance(app);
                log.info("Storage: Firebase Realtime Database at {}", props.firebase().databaseUrl());
            } catch (IOException e) {
                throw new IllegalStateException("Cannot read the Firebase service account key at "
                        + props.firebase().credentialsPath(), e);
            }
        }
        return database;
    }

    @Bean
    StorageBanner storageBanner() {
        if (!useFirebase()) {
            log.warn("Storage: IN MEMORY. Appointments and settings are lost when the app stops. "
                    + "Set FIREBASE_CREDENTIALS and FIREBASE_DATABASE_URL to use Firebase.");
        }
        if ("1234".equals(props.barber().pin())) {
            log.warn("The barber PIN is the default 1234. Set BARBER_PIN before real use.");
        }
        return new StorageBanner(useFirebase());
    }

    public record StorageBanner(boolean firebase) {
    }
}
