package com.team.student.backend;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "typerace")
public class TypingRaceProperties {

    private RaceConfig race = new RaceConfig();
    private AntiCheatConfig anticheat = new AntiCheatConfig();
    private WebSocketProps websocket = new WebSocketProps();
    private AdminSeedConfig admin = new AdminSeedConfig();

    public RaceConfig getRace() { return race; }
    public void setRace(RaceConfig race) { this.race = race; }

    public AntiCheatConfig getAnticheat() { return anticheat; }
    public void setAnticheat(AntiCheatConfig anticheat) { this.anticheat = anticheat; }

    public WebSocketProps getWebsocket() { return websocket; }
    public void setWebsocket(WebSocketProps websocket) { this.websocket = websocket; }

    public AdminSeedConfig getAdmin() { return admin; }
    public void setAdmin(AdminSeedConfig admin) { this.admin = admin; }

    public static class RaceConfig {
        private int countdownSeconds = 10;
        private int durationSeconds = 120;
        private int minPlayers = 2;
        private int maxPlayers = 8;
        private int reconnectGraceSeconds = 15;
        private long standingsIntervalMs = 500;

        public int getCountdownSeconds() { return countdownSeconds; }
        public void setCountdownSeconds(int countdownSeconds) { this.countdownSeconds = countdownSeconds; }
        public int getDurationSeconds() { return durationSeconds; }
        public void setDurationSeconds(int durationSeconds) { this.durationSeconds = durationSeconds; }
        public int getMinPlayers() { return minPlayers; }
        public void setMinPlayers(int minPlayers) { this.minPlayers = minPlayers; }
        public int getMaxPlayers() { return maxPlayers; }
        public void setMaxPlayers(int maxPlayers) { this.maxPlayers = maxPlayers; }
        public int getReconnectGraceSeconds() { return reconnectGraceSeconds; }
        public void setReconnectGraceSeconds(int reconnectGraceSeconds) { this.reconnectGraceSeconds = reconnectGraceSeconds; }
        public long getStandingsIntervalMs() { return standingsIntervalMs; }
        public void setStandingsIntervalMs(long standingsIntervalMs) { this.standingsIntervalMs = standingsIntervalMs; }
    }

    public static class AntiCheatConfig {
        private int maxBatchSize = 128;
        private double maxWpmThreshold = 220.0;
        private int maxBurstChars = 45;
        private long burstWindowMs = 250;
        private double maxCharsPerSecond = 30.0;
        private int maxMessagesPerSecond = 35;
        private long minCompletionMs = 1500;
        private int maxRepeatedViolations = 5;

        public int getMaxBatchSize() { return maxBatchSize; }
        public void setMaxBatchSize(int maxBatchSize) { this.maxBatchSize = maxBatchSize; }
        public double getMaxWpmThreshold() { return maxWpmThreshold; }
        public void setMaxWpmThreshold(double maxWpmThreshold) { this.maxWpmThreshold = maxWpmThreshold; }
        public int getMaxBurstChars() { return maxBurstChars; }
        public void setMaxBurstChars(int maxBurstChars) { this.maxBurstChars = maxBurstChars; }
        public long getBurstWindowMs() { return burstWindowMs; }
        public void setBurstWindowMs(long burstWindowMs) { this.burstWindowMs = burstWindowMs; }
        public double getMaxCharsPerSecond() { return maxCharsPerSecond; }
        public void setMaxCharsPerSecond(double maxCharsPerSecond) { this.maxCharsPerSecond = maxCharsPerSecond; }
        public int getMaxMessagesPerSecond() { return maxMessagesPerSecond; }
        public void setMaxMessagesPerSecond(int maxMessagesPerSecond) { this.maxMessagesPerSecond = maxMessagesPerSecond; }
        public long getMinCompletionMs() { return minCompletionMs; }
        public void setMinCompletionMs(long minCompletionMs) { this.minCompletionMs = minCompletionMs; }
        public int getMaxRepeatedViolations() { return maxRepeatedViolations; }
        public void setMaxRepeatedViolations(int maxRepeatedViolations) { this.maxRepeatedViolations = maxRepeatedViolations; }
    }

    public static class WebSocketProps {
        private List<String> allowedOriginPatterns = List.of("http://localhost:*", "http://127.0.0.1:*", "https://localhost:*");

        public List<String> getAllowedOriginPatterns() { return allowedOriginPatterns; }
        public void setAllowedOriginPatterns(List<String> allowedOriginPatterns) { this.allowedOriginPatterns = allowedOriginPatterns; }
    }

    public static class AdminSeedConfig {
        private String username = "admin";
        private String displayName = "Arena Admin";
        private String password = "Admin@12345";

        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getDisplayName() { return displayName; }
        public void setDisplayName(String displayName) { this.displayName = displayName; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
    }
}
