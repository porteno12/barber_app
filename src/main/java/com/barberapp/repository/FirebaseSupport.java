package com.barberapp.repository;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.Query;
import com.google.firebase.database.ValueEventListener;

/** Turns the Firebase Admin SDK's callback API into blocking calls with a timeout. */
final class FirebaseSupport {

    private static final long TIMEOUT_SECONDS = 10;

    private FirebaseSupport() {
    }

    static DataSnapshot read(Query query) {
        CompletableFuture<DataSnapshot> future = new CompletableFuture<>();
        query.addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                future.complete(snapshot);
            }

            @Override
            public void onCancelled(DatabaseError error) {
                future.completeExceptionally(error.toException());
            }
        });
        return await(future);
    }

    static <T> T await(Future<T> future) {
        try {
            return future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new StorageException("Interrupted while waiting for Firebase", e);
        } catch (ExecutionException e) {
            throw new StorageException("Firebase request failed", e.getCause());
        } catch (TimeoutException e) {
            throw new StorageException("Firebase did not answer within " + TIMEOUT_SECONDS + " seconds", e);
        }
    }
}
