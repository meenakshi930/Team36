package com.team.student.backend;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.support.MessageHandlingRunnable;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;
import org.springframework.web.socket.server.support.HttpSessionHandshakeInterceptor;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final TypingRaceProperties properties;
    private final WebSocketAuthChannelInterceptor authChannelInterceptor;

    public WebSocketConfig(TypingRaceProperties properties,
                           WebSocketAuthChannelInterceptor authChannelInterceptor) {
        this.properties = properties;
        this.authChannelInterceptor = authChannelInterceptor;
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic", "/queue")
            .setTaskScheduler(raceTaskScheduler())
            .setHeartbeatValue(new long[]{10000, 10000});
        registry.setApplicationDestinationPrefixes("/app");
        registry.setUserDestinationPrefix("/user");
        registry.setPreservePublishOrder(true);
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        String[] patterns = properties.getWebsocket().getAllowedOriginPatterns().toArray(String[]::new);
        registry.addEndpoint("/ws")
            .addInterceptors(new HttpSessionHandshakeInterceptor())
            .setAllowedOriginPatterns(patterns)
            .withSockJS();
    }

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registry) {
        registry.setMessageSizeLimit(64 * 1024);
        registry.setSendBufferSizeLimit(512 * 1024);
        registry.setSendTimeLimit(20 * 1000);
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(authChannelInterceptor);
        registration.taskExecutor(wsInboundExecutor());
    }

    @Bean
    ThreadPoolTaskExecutor wsInboundExecutor() {
        SessionOrderedTaskExecutor executor = new SessionOrderedTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(16);
        executor.setThreadNamePrefix("ws-inbound-");
        executor.initialize();
        return executor;
    }

    @Bean
    TaskScheduler raceTaskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(6);
        scheduler.setThreadNamePrefix("race-scheduler-");
        scheduler.initialize();
        return scheduler;
    }

    /**
     * Executes inbound STOMP frames concurrently across sessions while guaranteeing strict FIFO
     * ordering per WebSocket sessionId so rapid typing batches never overtake each other.
     */
    private static final class SessionOrderedTaskExecutor extends ThreadPoolTaskExecutor {
        private final ConcurrentHashMap<String, SerialQueue> queues = new ConcurrentHashMap<>();

        @Override
        public void execute(Runnable task) {
            String sessionId = null;
            if (task instanceof MessageHandlingRunnable mhr) {
                sessionId = SimpMessageHeaderAccessor.getSessionId(mhr.getMessage().getHeaders());
            }
            if (sessionId == null) {
                super.execute(task);
                return;
            }
            final String resolvedSessionId = sessionId;
            queues.computeIfAbsent(resolvedSessionId, ignored -> new SerialQueue(resolvedSessionId, queues))
                .enqueue(task);
        }

        private void dispatchRaw(Runnable task) {
            super.execute(task);
        }

        private final class SerialQueue {
            private final String sessionId;
            private final ConcurrentHashMap<String, SerialQueue> registry;
            private final Deque<Runnable> tasks = new ArrayDeque<>();
            private boolean running;

            private SerialQueue(String sessionId, ConcurrentHashMap<String, SerialQueue> registry) {
                this.sessionId = sessionId;
                this.registry = registry;
            }

            synchronized void enqueue(Runnable task) {
                tasks.addLast(task);
                if (!running) {
                    running = true;
                    scheduleNext();
                }
            }

            private void scheduleNext() {
                dispatchRaw(() -> {
                    Runnable next;
                    synchronized (this) {
                        next = tasks.pollFirst();
                        if (next == null) {
                            running = false;
                            registry.remove(sessionId, this);
                            return;
                        }
                    }
                    try {
                        next.run();
                    } finally {
                        synchronized (this) {
                            if (tasks.isEmpty()) {
                                running = false;
                                registry.remove(sessionId, this);
                            } else {
                                scheduleNext();
                            }
                        }
                    }
                });
            }
        }
    }
}
