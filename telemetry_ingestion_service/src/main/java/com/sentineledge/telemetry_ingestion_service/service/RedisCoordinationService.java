package com.sentineledge.telemetry_ingestion_service.service;


import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RedisCoordinationService {
    private final StringRedisTemplate stringRedisTemplate;

    // Lock prefix and quarantine prefix
    private static final String LOCK_PREFIX = "lock:device:";
    private static final String QUARANTINE_PREFIX = "quarantine:"; // and TTL for it.

    // metoda prin care incerc sa obtin un lock distribuit pentru un device.
    // Voi returna UUID-ul daca am reusit sa obtin lock-ul, sau null daca el e detinut de altcineva

    public String tryAcquireDeviceLock(UUID deviceId, Duration ttl) {
        String key = LOCK_PREFIX + deviceId.toString();
        String lockToken = UUID.randomUUID().toString();
        // echivalentul comenzii redis
        // SET lock:device:{id} {token} NX EX {ttl}   NX not exist  EX expire
        Boolean acquired =  stringRedisTemplate.opsForValue().setIfAbsent(key, lockToken, ttl);

        if (Boolean.TRUE.equals(acquired)) {
            return lockToken;
        }
        return null;
    }

    // metoda pt eliberarea lock-ului (daca si numai daca apartine cererii curente)
    // pt asta, verific tokenul.
    public void releaseDeviceLock(UUID deviceId, String lockToken) {
        if (lockToken == null) {
            return;
        }
        String key = LOCK_PREFIX + deviceId.toString();
        String currOwner = stringRedisTemplate.opsForValue().get(key);
        if (lockToken.equals(currOwner)) {
            stringRedisTemplate.delete(key);
        }
    }

    // pune device-ul in auto-carantina in redis pt o durata limitata (ttl-ul setat)
    public void putDeviceInQuarantine(UUID deviceId, int ttlSeconds) {
        String key = QUARANTINE_PREFIX + deviceId.toString();
        stringRedisTemplate.opsForValue().set(key, "AUTO_QUARANTINED", Duration.ofSeconds(ttlSeconds));
    }

    // verific in redis daca device-ul e in carantina:
    public boolean isDeviceInQuarantine(UUID deviceId) {
        String key = QUARANTINE_PREFIX + deviceId.toString();
        // daca gasesc in cache-ul redis efectiv cheia key -> inseamna ca ttl ul inca nu a expirat
        // deci device-ul ar fi in carantina:
        return Boolean.TRUE.equals(stringRedisTemplate.hasKey(key));
    }
}
