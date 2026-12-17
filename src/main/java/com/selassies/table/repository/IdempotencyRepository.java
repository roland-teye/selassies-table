package com.selassies.table.repository;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Repository;

import com.selassies.table.model.IdempotencyRecord;

@Repository
public class IdempotencyRepository {

    private final Map<String, IdempotencyRecord> store = new ConcurrentHashMap<>();

    public Optional<IdempotencyRecord> findByKey(String key) {
        return Optional.ofNullable(store.get(key));
    }

    public Optional<IdempotencyRecord> saveIfAbsent(IdempotencyRecord record) {
        return Optional.ofNullable(store.putIfAbsent(record.key(), record));
    }

    public int deleteCreatedBefore(Instant cutoff) {
        int removed = 0;
        for (Map.Entry<String, IdempotencyRecord> entry : store.entrySet()) {
            if (entry.getValue().createdAt().isBefore(cutoff) && store.remove(entry.getKey(), entry.getValue())) {
                removed++;
            }
        }
        return removed;
    }

    public void deleteByKey(String key) {
        store.remove(key);
    }
}