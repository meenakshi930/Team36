package com.team.student.backend;

import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class WebSocketSessionRegistry {

    private final ConcurrentHashMap<String, SessionRecord> sessions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Set<String>> userSessions = new ConcurrentHashMap<>();

    public void registerSession(String sessionId, String username) {
        if (sessionId == null || username == null) return;
        sessions.put(sessionId, new SessionRecord(sessionId, username));
        userSessions.computeIfAbsent(username.toLowerCase(), k -> ConcurrentHashMap.newKeySet()).add(sessionId);
    }

    /**
     * Records a subscription for the given session.
     * Returns false if this exact destination is already subscribed on the same session (duplicate).
     */
    public boolean addSubscription(String sessionId, String subscriptionId, String destination,
                                   String roomCode, Long raceId) {
        SessionRecord record = sessions.get(sessionId);
        if (record == null) {
            return true;
        }
        boolean added = record.destinations.add(destination);
        if (!added) {
            return false;
        }
        if (subscriptionId != null) {
            record.subscriptionDestinations.put(subscriptionId, destination);
        }
        if (roomCode != null) {
            record.roomCodes.add(roomCode.toUpperCase());
        }
        if (raceId != null) {
            record.raceIds.add(raceId);
        }
        return true;
    }

    public void removeSubscription(String sessionId, String subscriptionId) {
        SessionRecord record = sessions.get(sessionId);
        if (record == null || subscriptionId == null) return;
        String dest = record.subscriptionDestinations.remove(subscriptionId);
        if (dest != null) {
            record.destinations.remove(dest);
        }
    }

    public SessionRecord unregisterSession(String sessionId) {
        if (sessionId == null) return null;
        SessionRecord removed = sessions.remove(sessionId);
        if (removed != null) {
            Set<String> ids = userSessions.get(removed.username.toLowerCase());
            if (ids != null) {
                ids.remove(sessionId);
                if (ids.isEmpty()) {
                    userSessions.remove(removed.username.toLowerCase(), ids);
                }
            }
        }
        return removed;
    }

    public boolean hasActiveSession(String username) {
        if (username == null) return false;
        Set<String> ids = userSessions.get(username.toLowerCase());
        return ids != null && !ids.isEmpty();
    }

    public String getUsername(String sessionId) {
        SessionRecord record = sessions.get(sessionId);
        return record == null ? null : record.username;
    }

    public static final class SessionRecord {
        private final String sessionId;
        private final String username;
        private final Set<String> destinations = ConcurrentHashMap.newKeySet();
        private final ConcurrentHashMap<String, String> subscriptionDestinations = new ConcurrentHashMap<>();
        private final Set<String> roomCodes = ConcurrentHashMap.newKeySet();
        private final Set<Long> raceIds = ConcurrentHashMap.newKeySet();

        public SessionRecord(String sessionId, String username) {
            this.sessionId = sessionId;
            this.username = username;
        }

        public String getSessionId() { return sessionId; }
        public String getUsername() { return username; }
        public Set<String> getRoomCodes() { return Collections.unmodifiableSet(roomCodes); }
        public Set<Long> getRaceIds() { return Collections.unmodifiableSet(raceIds); }
    }
}
