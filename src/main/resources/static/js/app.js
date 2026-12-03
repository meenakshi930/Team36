const PASSAGE_MODES = [
    'GENERAL', 'EASY', 'MEDIUM', 'HARD', 'TECHNICAL', 'PROGRAMMING', 'QUOTES', 'PRACTICE'
];

const state = {
    user: null,
    view: 'arena',
    roomCode: null,
    room: null,
    raceId: null,
    raceStatus: null,
    passageText: '',
    lastQueuedText: '',
    sequence: 0,
    startsAtMs: null,
    endsAtMs: null,
    timerHandle: null,
    client: null,
    subscriptions: {},
    lbWindow: 'all',
    lbMode: '',
    lbPage: 0,
    lbTotalPages: 0
};

const $ = (sel) => document.querySelector(sel);
const $$ = (sel) => Array.from(document.querySelectorAll(sel));

function esc(value) {
    return String(value ?? '').replace(/[&<>"']/g, (ch) => ({
        '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
    }[ch]));
}

function getCsrfHeaderAndToken() {
    const cookieMatch = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/);
    const cookieToken = cookieMatch ? decodeURIComponent(cookieMatch[1]) : null;
    const metaToken = $('meta[name="_csrf"]')?.getAttribute('content');
    const metaHeader = $('meta[name="_csrf_header"]')?.getAttribute('content') || 'X-XSRF-TOKEN';
    if (cookieToken) {
        return { header: 'X-XSRF-TOKEN', token: cookieToken };
    }
    if (metaToken) {
        return { header: metaHeader, token: metaToken };
    }
    return { header: 'X-XSRF-TOKEN', token: '' };
}

async function apiFetch(url, options = {}) {
    const method = (options.method || 'GET').toUpperCase();
    const headers = new Headers(options.headers || {});
    if (options.body && !headers.has('Content-Type')) {
        headers.set('Content-Type', 'application/json');
    }
    if (method !== 'GET' && method !== 'HEAD') {
        let csrf = getCsrfHeaderAndToken();
        if (!csrf.token) {
            await fetch('/api/auth/csrf', { credentials: 'same-origin' });
            csrf = getCsrfHeaderAndToken();
        }
        if (csrf.token) {
            headers.set(csrf.header, csrf.token);
        }
    }
    const response = await fetch(url, { ...options, method, headers, credentials: 'same-origin' });
    const text = await response.text();
    let data = null;
    try { data = text ? JSON.parse(text) : null; } catch { data = { message: text }; }
    if (!response.ok) {
        const msg = data?.message || data?.error || `Request failed (${response.status})`;
        throw new Error(msg);
    }
    return data;
}

function showToast(message, isError = false) {
    const toast = $('#global-toast');
    toast.textContent = message;
    toast.classList.toggle('error', isError);
    toast.classList.remove('hidden');
    clearTimeout(showToast._timer);
    showToast._timer = setTimeout(() => toast.classList.add('hidden'), 4500);
}

function populateModeSelects() {
    $$('.mode-select').forEach((select) => {
        select.innerHTML = PASSAGE_MODES.map((m) => `<option value="${m}">${m}</option>`).join('');
    });
    const lbMode = $('#lb-mode-filter');
    lbMode.innerHTML = `<option value="">All Modes</option>` +
        PASSAGE_MODES.map((m) => `<option value="${m}">${m}</option>`).join('');
}

function switchView(viewName) {
    state.view = viewName;
    $$('.view').forEach((v) => v.classList.add('hidden'));
    $$('.nav-btn').forEach((b) => b.classList.toggle('active', b.dataset.view === viewName));
    $(`#view-${viewName}`).classList.remove('hidden');

    if (viewName === 'leaderboard') loadLeaderboard();
    if (viewName === 'profile' && state.user?.authenticated) loadProfile();
    if (viewName === 'admin' && state.user?.role === 'ADMIN') loadAdminAll();
}

function updateAuthUI() {
    const auth = state.user;
    const isAuth = Boolean(auth?.authenticated);

    $('#auth-gate').classList.toggle('hidden', isAuth);
    $('#arena-hub').classList.toggle('hidden', !isAuth || Boolean(state.roomCode));
    $('#room-session').classList.toggle('hidden', !isAuth || !state.roomCode);

    $('#user-badge').classList.toggle('hidden', !isAuth);
    $('#logout-btn').classList.toggle('hidden', !isAuth);
    $('#nav-profile').classList.toggle('hidden', !isAuth);
    $('#nav-admin').classList.toggle('hidden', auth?.role !== 'ADMIN');

    if (isAuth) {
        $('#user-badge').textContent = `${auth.displayName} (@${auth.username}) · ${auth.role}`;
        if (!state.roomCode) {
            loadPublicRooms();
        }
    }
}

async function refreshAuth() {
    try {
        state.user = await apiFetch('/api/auth/me');
    } catch {
        state.user = { authenticated: false };
    }
    updateAuthUI();
}

// ==================== AUTH HANDLERS ====================
async function handleGuest(e) {
    e.preventDefault();
    try {
        const nickname = $('#guest-nickname').value.trim();
        state.user = await apiFetch('/api/auth/guest', {
            method: 'POST',
            body: JSON.stringify({ nickname })
        });
        updateAuthUI();
        showToast(`Joined as ${state.user.displayName}`);
    } catch (err) {
        showToast(err.message, true);
    }
}

async function handleLogin(e) {
    e.preventDefault();
    try {
        state.user = await apiFetch('/api/auth/login', {
            method: 'POST',
            body: JSON.stringify({
                username: $('#login-username').value.trim(),
                password: $('#login-password').value
            })
        });
        $('#login-password').value = '';
        updateAuthUI();
        showToast(`Welcome back, ${state.user.displayName}`);
    } catch (err) {
        showToast(err.message, true);
    }
}

async function handleRegister(e) {
    e.preventDefault();
    try {
        state.user = await apiFetch('/api/auth/register', {
            method: 'POST',
            body: JSON.stringify({
                username: $('#register-username').value.trim(),
                displayName: $('#register-display').value.trim(),
                password: $('#register-password').value
            })
        });
        $('#register-password').value = '';
        updateAuthUI();
        showToast(`Account created! Welcome, ${state.user.displayName}`);
    } catch (err) {
        showToast(err.message, true);
    }
}

async function handleLogout() {
    try {
        if (state.roomCode) {
            await leaveRoomSilently();
        }
        await apiFetch('/api/auth/logout', { method: 'POST' });
    } catch { /* ignore */ }
    disconnectWs();
    resetRoomState();
    state.user = { authenticated: false };
    updateAuthUI();
    switchView('arena');
    showToast('Signed out');
}

// ==================== ROOM & MATCHMAKING ====================
async function loadPublicRooms() {
    try {
        const rooms = await apiFetch('/api/rooms/public');
        const box = $('#public-rooms-list');
        if (!rooms || !rooms.length) {
            box.innerHTML = '<p class="hint">No public waiting rooms yet. Create one or start Quick Matchmaking!</p>';
            return;
        }
        box.innerHTML = rooms.map((r) => `
            <div class="public-room-row">
                <div>
                    <strong>Room ${esc(r.roomCode)}</strong> · ${esc(r.passageTitle)}
                    <div class="hint">Host: ${esc(r.hostUsername)} · Mode: ${esc(r.passageMode)} · ${r.participantCount}/${r.maxPlayers} players</div>
                </div>
                <button class="btn primary small join-public-btn" data-code="${esc(r.roomCode)}" type="button">Join</button>
            </div>
        `).join('');
        box.querySelectorAll('.join-public-btn').forEach((btn) => {
            btn.addEventListener('click', () => joinRoomByCode(btn.dataset.code));
        });
    } catch (err) {
        showToast(err.message, true);
    }
}

async function createRoom(e) {
    e.preventDefault();
    try {
        const room = await apiFetch('/api/rooms', {
            method: 'POST',
            body: JSON.stringify({
                inviteOnly: $('#invite-only').checked,
                mode: $('#create-mode').value
            })
        });
        enterRoom(room);
    } catch (err) {
        showToast(err.message, true);
    }
}

async function matchmake(e) {
    e.preventDefault();
    try {
        const room = await apiFetch('/api/rooms/matchmaking', {
            method: 'POST',
            body: JSON.stringify({ mode: $('#match-mode').value })
        });
        enterRoom(room);
    } catch (err) {
        showToast(err.message, true);
    }
}

async function joinRoomFormSubmit(e) {
    e.preventDefault();
    await joinRoomByCode($('#room-code-input').value.trim().toUpperCase());
}

async function joinRoomByCode(code) {
    if (!code) return;
    try {
        const room = await apiFetch(`/api/rooms/${encodeURIComponent(code)}/join`, {
            method: 'POST',
            body: JSON.stringify({})
        });
        enterRoom(room);
    } catch (err) {
        showToast(err.message, true);
    }
}

async function toggleReady() {
    if (!state.room) return;
    const me = state.room.participants.find((p) => p.username.toLowerCase() === state.user.username.toLowerCase());
    const nextReady = !(me?.ready);
    try {
        const room = await apiFetch(`/api/rooms/${encodeURIComponent(state.roomCode)}/ready`, {
            method: 'POST',
            body: JSON.stringify({ ready: nextReady })
        });
        renderRoom(room);
    } catch (err) {
        showToast(err.message, true);
    }
}

async function startRaceHost() {
    try {
        const room = await apiFetch(`/api/rooms/${encodeURIComponent(state.roomCode)}/start`, {
            method: 'POST'
        });
        renderRoom(room);
    } catch (err) {
        showToast(err.message, true);
    }
}

async function leaveRoomSilently() {
    if (!state.roomCode) return;
    try {
        await apiFetch(`/api/rooms/${encodeURIComponent(state.roomCode)}/leave`, { method: 'POST' });
    } catch { /* ignore */ }
}

async function leaveRoom() {
    await leaveRoomSilently();
    disconnectWs();
    resetRoomState();
    updateAuthUI();
}

function resetRoomState() {
    clearInterval(state.timerHandle);
    state.timerHandle = null;
    state.roomCode = null;
    sessionStorage.removeItem('typerace_room');
    state.room = null;
    state.raceId = null;
    state.raceStatus = null;
    state.passageText = '';
    state.lastQueuedText = '';
    state.sequence = 0;
    state.startsAtMs = null;
    state.endsAtMs = null;
    $('#typing-input').value = '';
    $('#typing-input').disabled = true;
    $('#passage-display').textContent = 'The passage is kept hidden by the server until the synchronized race starts.';
    $('#countdown').textContent = '—';
    $('#hud-timer').textContent = '--s';
    $('#hud-wpm').textContent = '0.0';
    $('#hud-accuracy').textContent = '0.0%';
    $('#hud-progress').textContent = '0%';
    $('#standings-list').innerHTML = '<p class="hint">Standings appear once the race starts.</p>';
    $('#results-card').classList.add('hidden');
    $('#lobby-panel').classList.remove('hidden');
    $('#race-arena').classList.remove('hidden');
}

function enterRoom(room) {
    disconnectWs();
    resetRoomState();
    state.roomCode = room.roomCode;
    sessionStorage.setItem('typerace_room', room.roomCode);
    state.raceId = room.raceId;
    state.raceStatus = room.raceStatus;
    updateAuthUI();
    renderRoom(room);
    connectWs();
}

function renderRoom(room) {
    state.room = room;
    state.raceId = room.raceId;
    state.raceStatus = room.raceStatus;

    $('#room-title').textContent = `Room ${room.roomCode} · ${room.passageTitle}`;
    $('#display-room-code').textContent = room.roomCode;
    $('#room-mode-pill').textContent = room.passageMode;
    $('#room-visibility-pill').textContent = room.inviteOnly ? 'Private Invite' : 'Public';
    $('#room-status-pill').textContent = room.status;
    $('#participant-count').textContent = String(room.participantCount);

    const isWaiting = room.status === 'WAITING';
    const isCountdown = room.status === 'COUNTDOWN';
    const isRacing = room.status === 'RACING';
    $('#lobby-panel').classList.toggle('hidden', isRacing || room.status === 'FINISHED');

    // Render 8 participant slots
    const grid = $('#participants-grid');
    const slots = [];
    for (let i = 0; i < room.maxPlayers; i++) {
        const p = room.participants[i];
        if (p) {
            slots.push(`
                <div class="slot-card">
                    <div class="slot-name">
                        <span>${esc(p.displayName)}</span>
                        <span class="conn-pill ${p.connected ? 'ok' : 'bad'}">${p.connected ? 'Online' : 'Offline'}</span>
                    </div>
                    <div class="hint">@${esc(p.username)}</div>
                    <div class="slot-meta">
                        ${p.host ? '<span class="pill">HOST</span>' : ''}
                        <span class="status-badge ${p.ready ? 'READY' : ''}">${p.ready ? 'READY' : 'NOT READY'}</span>
                    </div>
                </div>
            `);
        } else {
            slots.push('<div class="slot-card empty"><span class="hint">Open Slot</span></div>');
        }
    }
    grid.innerHTML = slots.join('');

    const me = room.participants.find((p) => p.username.toLowerCase() === state.user?.username?.toLowerCase());
    const isHost = room.hostUsername.toLowerCase() === state.user?.username?.toLowerCase();
    $('#ready-btn').textContent = me?.ready ? 'Cancel Ready' : 'Mark Ready';
    $('#ready-btn').disabled = !isWaiting;
    $('#start-race-btn').classList.toggle('hidden', !isHost || !isWaiting);
    $('#start-race-btn').disabled = room.participantCount < room.minPlayers;
    $('#lobby-hint').textContent = room.participantCount < room.minPlayers
        ? `Waiting for players (${room.participantCount}/${room.minPlayers} minimum required to start).`
        : isCountdown
            ? 'Countdown active! Get ready to type when the passage appears.'
            : 'Enough players joined. Mark ready or wait for the host to start!';

    if (isWaiting) {
        $('#countdown').textContent = '—';
        $('#race-status').textContent = 'Waiting in lobby...';
    }
}

// ==================== WEBSOCKET / STOMP ====================
function setWsStatus(text, cls) {
    const pill = $('#ws-status-pill');
    pill.textContent = text;
    pill.className = `conn-pill ${cls}`;
}

function connectWs() {
    if (!state.roomCode) return;
    if (state.client?.active) return;

    setWsStatus('Connecting...', 'warn');
    const csrf = getCsrfHeaderAndToken();
    const connectHeaders = csrf.token ? { [csrf.header]: csrf.token } : {};

    const client = new StompJs.Client({
        webSocketFactory: () => new SockJS('/ws'),
        connectHeaders,
        reconnectDelay: 2500,
        onConnect: () => {
            setWsStatus('Connected', 'ok');
            subscribeRoomAndRace();
            resyncRaceState();
        },
        onWebSocketClose: () => {
            setWsStatus('Reconnecting...', 'warn');
        },
        onStompError: (frame) => {
            setWsStatus('WS Error', 'bad');
            showToast(frame.headers?.message || 'WebSocket connection error', true);
        }
    });

    client.activate();
    state.client = client;
}

function disconnectWs() {
    Object.values(state.subscriptions).forEach((sub) => {
        try { sub.unsubscribe(); } catch { /* ignore */ }
    });
    state.subscriptions = {};
    if (state.client) {
        try { state.client.deactivate(); } catch { /* ignore */ }
        state.client = null;
    }
}

function subscribeOnce(key, destination, callback) {
    if (!state.client?.connected || state.subscriptions[key]) return;
    state.subscriptions[key] = state.client.subscribe(destination, (frame) => {
        try {
            callback(JSON.parse(frame.body));
        } catch (err) {
            console.error('Failed to parse STOMP frame', err);
        }
    });
}

function subscribeRoomAndRace() {
    if (!state.roomCode) return;
    subscribeOnce('room', `/topic/rooms/${state.roomCode}`, handleRoomEvent);
    subscribeOnce('acks', '/user/queue/acks', handleInputAck);
    subscribeOnce('errors', '/user/queue/errors', (err) => {
        showToast(err.reason || err.message || 'Server rejected action', true);
    });
    if (state.raceId) {
        subscribeOnce('race', `/topic/races/${state.raceId}`, handleRaceEvent);
    }
}

function handleRoomEvent(event) {
    if (event.type === 'ROOM_UPDATE' && event.room) {
        renderRoom(event.room);
        if (event.room.raceId && state.client?.connected) {
            subscribeOnce('race', `/topic/races/${event.room.raceId}`, handleRaceEvent);
        }
    } else if (event.type === 'COUNTDOWN') {
        $('#countdown').textContent = event.seconds > 0 ? String(event.seconds) : 'GO';
        $('#room-status-pill').textContent = 'COUNTDOWN';
        $('#lobby-panel').classList.add('hidden');
        $('#race-status').textContent = event.seconds > 0
            ? `Synchronized start in ${event.seconds}s...`
            : 'Launching race...';
    } else if (event.type === 'COUNTDOWN_CANCELLED') {
        $('#countdown').textContent = '—';
        showToast(event.reason || 'Countdown cancelled', true);
    } else if (event.type === 'RACE_STARTED') {
        beginLiveRace(event);
    } else if (event.type === 'RACE_FINISHED') {
        handleRaceFinished(event);
    }
}

function beginLiveRace(event) {
    state.raceId = event.raceId;
    state.raceStatus = 'RUNNING';
    state.passageText = event.text || '';
    state.lastQueuedText = '';
    state.sequence = 0;
    state.startsAtMs = Date.parse(event.serverStartTime);
    state.endsAtMs = Date.parse(event.serverEndTime);

    $('#room-status-pill').textContent = 'RACING';
    $('#lobby-panel').classList.add('hidden');
    $('#results-card').classList.add('hidden');
    $('#countdown').textContent = 'GO';
    $('#typing-input').value = '';
    $('#typing-input').disabled = false;
    $('#typing-input').focus();
    $('#resync-btn').classList.remove('hidden');
    $('#race-status').textContent = 'Race live! Type the passage below.';

    renderPassageHighlight('');
    subscribeOnce('race', `/topic/races/${state.raceId}`, handleRaceEvent);
    startCountdownTimer();
}

function startCountdownTimer() {
    clearInterval(state.timerHandle);
    const update = () => {
        if (!state.endsAtMs) return;
        const rem = Math.max(0, Math.ceil((state.endsAtMs - Date.now()) / 1000));
        $('#hud-timer').textContent = `${rem}s`;
    };
    update();
    state.timerHandle = setInterval(update, 250);
}

function handleRaceEvent(event) {
    if (event.type === 'STANDINGS_UPDATE') {
        renderStandings(event.standings || [], $('#standings-list'));
        if (typeof event.remainingSeconds === 'number') {
            $('#hud-timer').textContent = `${event.remainingSeconds}s`;
        }
        const me = (event.standings || []).find((s) => s.username.toLowerCase() === state.user?.username?.toLowerCase());
        if (me) {
            $('#hud-wpm').textContent = me.wpm.toFixed(1);
            $('#hud-accuracy').textContent = `${me.accuracy.toFixed(1)}%`;
            $('#hud-progress').textContent = `${me.progressPercent.toFixed(0)}%`;
        }
    } else if (event.type === 'PLAYER_DISCONNECTED') {
        showToast(`${event.displayName} disconnected (${event.graceSeconds}s grace period).`, true);
    } else if (event.type === 'PLAYER_RECONNECTED') {
        showToast(`${event.displayName} reconnected!`);
    } else if (event.type === 'RACE_RESULT') {
        if (event.username.toLowerCase() === state.user?.username?.toLowerCase()) {
            showPersonalResult(event);
        }
    } else if (event.type === 'RACE_FINISHED') {
        handleRaceFinished(event);
    }
}

function handleRaceFinished(event) {
    clearInterval(state.timerHandle);
    state.raceStatus = event.status || 'COMPLETED';
    $('#room-status-pill').textContent = state.raceStatus;
    $('#typing-input').disabled = true;
    $('#hud-timer').textContent = '0s';
    $('#race-status').textContent = `Race ${state.raceStatus.toLowerCase()}.`;

    const standings = event.standings || [];
    renderStandings(standings, $('#standings-list'));
    renderStandings(standings, $('#final-standings-list'));

    const me = standings.find((s) => s.username.toLowerCase() === state.user?.username?.toLowerCase());
    if (me && $('#results-card').classList.contains('hidden')) {
        showPersonalResult({
            position: me.position,
            wpm: me.wpm,
            accuracy: me.accuracy,
            completionTimeMs: me.completionTimeMs || 0,
            totalChars: 0,
            incorrectChars: 0,
            flagged: me.flagged,
            unfinished: me.unfinished
        });
    }
    $('#results-card').classList.remove('hidden');
}

function showPersonalResult(res) {
    $('#typing-input').disabled = true;
    $('#results-card').classList.remove('hidden');
    $('#result-headline').textContent = res.unfinished ? 'Race Ended (Unfinished)' : 'Race Complete!';
    $('#res-position').textContent = `#${res.position || '-'}`;
    $('#res-wpm').textContent = Number(res.wpm || 0).toFixed(1);
    $('#res-accuracy').textContent = `${Number(res.accuracy || 0).toFixed(1)}%`;
    const secs = ((res.completionTimeMs || 0) / 1000).toFixed(1);
    const errText = res.totalChars ? `${res.incorrectChars || 0}/${res.totalChars} err` : (res.unfinished ? 'Unfinished' : 'Verified');
    $('#res-mistakes').textContent = `${secs}s · ${errText}`;

    const warn = $('#suspicious-warning');
    if (res.flagged) {
        warn.textContent = 'This result was flagged by anti-cheat checks and is excluded from verified leaderboards pending admin review.';
        warn.classList.remove('hidden');
    } else {
        warn.classList.add('hidden');
    }
}

// ==================== TYPING DIFF & BATCH QUEUE ====================
function handleTypingInput() {
    if (!state.client?.connected || state.raceStatus !== 'RUNNING' || !state.passageText) return;

    const input = $('#typing-input');
    let current = input.value;
    if (current.length > state.passageText.length) {
        current = current.slice(0, state.passageText.length);
        input.value = current;
    }

    renderPassageHighlight(current);

    const prev = state.lastQueuedText;
    if (current === prev) return;

    // Find minimal diff [prefix .. len - suffix)
    let prefix = 0;
    const minLen = Math.min(prev.length, current.length);
    while (prefix < minLen && prev[prefix] === current[prefix]) {
        prefix++;
    }
    let suffix = 0;
    while (suffix < (prev.length - prefix) && suffix < (current.length - prefix)
        && prev[prev.length - 1 - suffix] === current[current.length - 1 - suffix]) {
        suffix++;
    }

    let remainingDeletes = prev.length - prefix - suffix;
    let remainingInsert = current.slice(prefix, current.length - suffix);
    let offset = prefix;

    // Emit bounded batches (max 128 chars per operation)
    while (remainingDeletes > 0 || remainingInsert.length > 0) {
        const delChunk = Math.min(128, remainingDeletes);
        const insChunk = remainingDeletes > 128 ? '' : remainingInsert.slice(0, 128);
        remainingDeletes -= delChunk;
        remainingInsert = remainingInsert.slice(insChunk.length);

        const isLastBatch = remainingDeletes === 0 && remainingInsert.length === 0;
        const finished = isLastBatch && current.length >= state.passageText.length;

        state.client.publish({
            destination: `/app/races/${state.raceId}/input`,
            body: JSON.stringify({
                batchStartOffset: offset,
                deleteCount: delChunk,
                text: insChunk,
                clientSequence: state.sequence++,
                finished
            })
        });
        offset += insChunk.length;
    }

    state.lastQueuedText = current;
}

function handleInputAck(ack) {
    $('#hud-wpm').textContent = Number(ack.wpm || 0).toFixed(1);
    $('#hud-accuracy').textContent = `${Number(ack.accuracy || 0).toFixed(1)}%`;
    $('#hud-progress').textContent = `${Number(ack.progressPercent || 0).toFixed(0)}%`;

    if (ack.resyncRequired) {
        const restored = ack.reconstructedText || '';
        $('#typing-input').value = restored;
        state.lastQueuedText = restored;
        state.sequence = ack.nextSequence;
        renderPassageHighlight(restored);
        $('#race-status').textContent = `Resynced: ${ack.reason}`;
    } else if (ack.completed) {
        $('#typing-input').disabled = true;
        $('#race-status').textContent = 'Finished! Waiting for remaining racers...';
    }
}

async function resyncRaceState() {
    if (!state.raceId) return;
    try {
        const rs = await apiFetch(`/api/races/${state.raceId}/state`);
        state.raceStatus = rs.raceStatus;
        if (rs.text) {
            state.passageText = rs.text;
        }
        if (rs.serverStartTime) state.startsAtMs = Date.parse(rs.serverStartTime);
        if (rs.serverEndTime) state.endsAtMs = Date.parse(rs.serverEndTime);

        if (rs.raceStatus === 'RUNNING') {
            $('#lobby-panel').classList.add('hidden');
            $('#typing-input').disabled = rs.completed || rs.unfinished;
            const restored = rs.reconstructedText || '';
            $('#typing-input').value = restored;
            state.lastQueuedText = restored;
            state.sequence = rs.nextSequence || 0;
            renderPassageHighlight(restored);
            $('#resync-btn').classList.remove('hidden');
            startCountdownTimer();
        }
        if (rs.standings?.length) {
            renderStandings(rs.standings, $('#standings-list'));
        }
    } catch { /* ignore if not ready */ }
}

function renderPassageHighlight(typed) {
    const container = $('#passage-display');
    const passage = state.passageText;
    if (!passage) {
        container.textContent = 'The passage is kept hidden by the server until the synchronized race starts.';
        return;
    }

    const fragment = document.createDocumentFragment();
    for (let i = 0; i < passage.length; i++) {
        const span = document.createElement('span');
        span.textContent = passage[i];
        if (i < typed.length) {
            span.className = typed[i] === passage[i] ? 'char-correct' : 'char-incorrect';
        } else if (i === typed.length) {
            span.className = 'char-current';
        } else {
            span.className = 'char-pending';
        }
        fragment.appendChild(span);
    }
    container.innerHTML = '';
    container.appendChild(fragment);
}

function renderStandings(standings, targetEl) {
    if (!standings.length) {
        targetEl.innerHTML = '<p class="hint">No racers yet.</p>';
        return;
    }
    targetEl.innerHTML = standings.map((s) => {
        const statusLabel = s.completed ? 'Completed'
            : !s.connected ? 'Disconnected'
            : s.unfinished ? 'Unfinished'
            : 'Racing';
        const fillClass = s.completed ? 'done' : (!s.connected || s.unfinished ? 'warn' : '');
        const badgeCls = s.flagged ? 'FLAGGED' : (s.completed ? 'VERIFIED' : (!s.connected ? 'DISCONNECTED' : (s.unfinished ? 'UNFINISHED' : '')));
        return `
            <div class="standing-row">
                <div class="standing-top">
                    <div class="standing-name">
                        <span>#${s.position}</span>
                        <span>${esc(s.displayName)}</span>
                        <span class="status-badge ${badgeCls}">${esc(statusLabel)}</span>
                        ${s.flagged ? '<span class="status-badge FLAGGED">Flagged</span>' : ''}
                    </div>
                    <div class="standing-metrics">
                        ${Number(s.wpm).toFixed(1)} WPM · ${Number(s.accuracy).toFixed(1)}% · ${Number(s.progressPercent).toFixed(0)}%
                    </div>
                </div>
                <div class="progress-track">
                    <div class="progress-fill ${fillClass}" style="width: ${Math.min(100, Math.max(0, s.progressPercent))}%"></div>
                </div>
            </div>
        `;
    }).join('');
}

// ==================== LEADERBOARD ====================
async function loadLeaderboard() {
    try {
        const params = new URLSearchParams({
            window: state.lbWindow,
            page: String(state.lbPage),
            size: '15'
        });
        if (state.lbMode) params.set('mode', state.lbMode);

        const data = await apiFetch(`/api/leaderboards?${params.toString()}`);
        state.lbTotalPages = data.totalPages || 0;
        const tbody = $('#leaderboard-body');
        if (!data.content || !data.content.length) {
            tbody.innerHTML = '<tr><td colspan="6" class="hint">No verified scores for this filter yet.</td></tr>';
        } else {
            tbody.innerHTML = data.content.map((row) => `
                <tr>
                    <td><strong>#${row.rank}</strong></td>
                    <td>${esc(row.displayName)} <span class="hint">@${esc(row.username)}</span></td>
                    <td><span class="pill">${esc(row.passageMode)}</span></td>
                    <td><strong>${Number(row.wpm).toFixed(1)}</strong></td>
                    <td>${Number(row.accuracy).toFixed(1)}%</td>
                    <td>${esc(new Date(row.submittedAt).toLocaleString())}</td>
                </tr>
            `).join('');
        }
        $('#lb-page-info').textContent = `Page ${data.page + 1} of ${Math.max(1, data.totalPages)} (${data.totalElements} verified)`;
        $('#lb-prev-btn').disabled = data.page <= 0;
        $('#lb-next-btn').disabled = data.page + 1 >= data.totalPages;
    } catch (err) {
        showToast(err.message, true);
    }
}

// ==================== PROFILE & SVG CHARTS ====================
async function loadProfile() {
    try {
        const p = await apiFetch('/api/profiles/me');
        $('#profile-title').textContent = `${p.displayName} (@${p.username}) · ${p.role}`;
        $('#profile-stats-grid').innerHTML = [
            ['Total Races', p.totalRacesPlayed],
            ['Completed', p.completedRaces],
            ['Wins', p.totalWins],
            ['Average WPM', Number(p.averageWpm).toFixed(1)],
            ['Best WPM', Number(p.bestWpm).toFixed(1)],
            ['Avg Accuracy', `${Number(p.averageAccuracy).toFixed(1)}%`],
            ['Best Accuracy', `${Number(p.bestAccuracy).toFixed(1)}%`]
        ].map(([label, val]) => `<div class="hud-stat"><span>${esc(label)}</span><strong>${esc(val)}</strong></div>`).join('');

        renderTrendChart('#wpm-chart', p.trends || [], 'wpm', '#3454d1', 'WPM');
        renderTrendChart('#accuracy-chart', p.trends || [], 'accuracy', '#137a4b', '%');

        const tbody = $('#profile-history-body');
        if (!p.recentHistory?.length) {
            tbody.innerHTML = '<tr><td colspan="8" class="hint">No races recorded yet.</td></tr>';
        } else {
            tbody.innerHTML = p.recentHistory.map((h) => `
                <tr>
                    <td>#${h.raceId}</td>
                    <td>${esc(h.passageTitle)}</td>
                    <td><span class="pill">${esc(h.passageMode)}</span></td>
                    <td>#${h.position}</td>
                    <td>${Number(h.wpm).toFixed(1)}</td>
                    <td>${Number(h.accuracy).toFixed(1)}%</td>
                    <td><span class="status-badge ${esc(h.resultStatus)}">${esc(h.resultStatus)}</span></td>
                    <td>${esc(new Date(h.submittedAt).toLocaleString())}</td>
                </tr>
            `).join('');
        }
    } catch (err) {
        showToast(err.message, true);
    }
}

function renderTrendChart(selector, points, key, color, unit) {
    const box = $(selector);
    if (!points.length) {
        box.innerHTML = '<p class="hint">Complete verified races to see your trend chart.</p>';
        return;
    }
    const width = 460, height = 160, pad = 26;
    const values = points.map((pt) => Number(pt[key] || 0));
    const minVal = key === 'accuracy' ? Math.max(0, Math.floor(Math.min(...values) - 5)) : 0;
    const maxVal = key === 'accuracy' ? 100 : Math.max(20, Math.ceil(Math.max(...values) * 1.15));
    const span = Math.max(1, maxVal - minVal);

    const coords = values.map((v, i) => {
        const x = points.length === 1 ? width / 2 : pad + (i / (points.length - 1)) * (width - pad * 2);
        const y = height - pad - ((v - minVal) / span) * (height - pad * 2);
        return { x, y, v };
    });

    const polyline = coords.map((c) => `${c.x.toFixed(1)},${c.y.toFixed(1)}`).join(' ');
    const circles = coords.map((c) =>
        `<circle cx="${c.x.toFixed(1)}" cy="${c.y.toFixed(1)}" r="4" fill="${color}"><title>${c.v.toFixed(1)} ${unit}</title></circle>`
    ).join('');

    box.innerHTML = `
        <svg class="chart-svg" viewBox="0 0 ${width} ${height}">
            <line x1="${pad}" y1="${pad}" x2="${pad}" y2="${height - pad}" stroke="#cbd5e1" />
            <line x1="${pad}" y1="${height - pad}" x2="${width - pad}" y2="${height - pad}" stroke="#cbd5e1" />
            <text x="4" y="${pad + 4}" font-size="10" fill="#5b687d">${maxVal}</text>
            <text x="4" y="${height - pad + 4}" font-size="10" fill="#5b687d">${minVal}</text>
            ${coords.length > 1 ? `<polyline fill="none" stroke="${color}" stroke-width="2.5" points="${polyline}" />` : ''}
            ${circles}
        </svg>
    `;
}

// ==================== ADMIN DASHBOARD ====================
async function loadAdminAll() {
    await Promise.all([loadAdminOverview(), loadAdminFlags(), loadAdminPassages(), loadAdminRacers(), loadAdminRaces()]);
}

async function loadAdminOverview() {
    try {
        const o = await apiFetch('/api/admin/overview');
        $('#admin-overview-grid').innerHTML = [
            ['Total Racers', o.totalRacers],
            ['Registered', o.registeredRacers],
            ['Active Rooms', o.activeRooms],
            ['Active Races', o.activeRaces],
            ['Completed Races', o.completedRaces],
            ['Active Passages', `${o.activePassages}/${o.totalPassages}`],
            ['Pending Reviews', o.pendingReviews]
        ].map(([k, v]) => `<div class="hud-stat"><span>${esc(k)}</span><strong>${esc(v)}</strong></div>`).join('');
    } catch (err) {
        showToast(err.message, true);
    }
}

async function loadAdminFlags() {
    try {
        const params = new URLSearchParams();
        const status = $('#admin-flag-status').value;
        const user = $('#admin-flag-user').value.trim();
        if (status) params.set('status', status);
        if (user) params.set('username', user);
        const data = await apiFetch(`/api/admin/flags?${params.toString()}`);
        const tbody = $('#admin-flags-body');
        if (!data.content?.length) {
            tbody.innerHTML = '<tr><td colspan="7" class="hint">No flags matching filter.</td></tr>';
            return;
        }
        tbody.innerHTML = data.content.map((f) => `
            <tr>
                <td>#${f.id}</td>
                <td>${esc(f.username)}</td>
                <td>Race #${f.raceId} (${esc(f.roomCode || '-')})</td>
                <td><span class="pill">${esc(f.category)}</span> <span class="pill">${esc(f.severity)}</span></td>
                <td>${esc(f.reason)}<div class="hint">${esc(f.metadata)}</div></td>
                <td><span class="status-badge ${esc(f.reviewStatus)}">${esc(f.reviewStatus)}</span></td>
                <td>
                    <div class="btn-row">
                        <button class="btn secondary small flag-review-btn" data-id="${f.id}" data-dec="APPROVE" type="button">Approve</button>
                        <button class="btn danger small flag-review-btn" data-id="${f.id}" data-dec="REJECT" type="button">Reject</button>
                    </div>
                </td>
            </tr>
        `).join('');
        tbody.querySelectorAll('.flag-review-btn').forEach((btn) => {
            btn.addEventListener('click', async () => {
                try {
                    await apiFetch(`/api/admin/flags/${btn.dataset.id}/review`, {
                        method: 'POST',
                        body: JSON.stringify({ decision: btn.dataset.dec, note: `Reviewed via dashboard` })
                    });
                    showToast(`Flag #${btn.dataset.id} marked ${btn.dataset.dec}`);
                    loadAdminOverview();
                    loadAdminFlags();
                } catch (err) {
                    showToast(err.message, true);
                }
            });
        });
    } catch (err) {
        showToast(err.message, true);
    }
}

async function loadAdminPassages() {
    try {
        const list = await apiFetch('/api/admin/passages');
        const tbody = $('#admin-passages-body');
        tbody.innerHTML = list.map((p) => `
            <tr>
                <td><strong>${esc(p.title)}</strong><div class="hint">${esc(p.text.slice(0, 90))}...</div></td>
                <td><span class="pill">${esc(p.mode)}</span></td>
                <td>${esc(p.difficulty)}</td>
                <td>${p.length}</td>
                <td><span class="status-badge ${p.active ? 'VERIFIED' : 'DISCONNECTED'}">${p.active ? 'Active' : 'Inactive'}</span></td>
                <td>
                    <div class="btn-row">
                        <button class="btn secondary small edit-passage-btn" data-id="${p.id}" type="button">Edit</button>
                        <button class="btn ${p.active ? 'danger' : 'secondary'} small toggle-passage-btn" data-id="${p.id}" data-active="${!p.active}" type="button">
                            ${p.active ? 'Deactivate' : 'Activate'}
                        </button>
                    </div>
                </td>
            </tr>
        `).join('');
        tbody.querySelectorAll('.edit-passage-btn').forEach((btn) => {
            btn.addEventListener('click', () => {
                const p = list.find((item) => String(item.id) === btn.dataset.id);
                if (!p) return;
                $('#passage-edit-id').value = p.id;
                $('#passage-title-input').value = p.title;
                $('#passage-mode-input').value = p.mode;
                $('#passage-diff-input').value = p.difficulty;
                $('#passage-text-input').value = p.text;
                $('#passage-cancel-edit-btn').classList.remove('hidden');
            });
        });
        tbody.querySelectorAll('.toggle-passage-btn').forEach((btn) => {
            btn.addEventListener('click', async () => {
                try {
                    await apiFetch(`/api/admin/passages/${btn.dataset.id}/active`, {
                        method: 'PATCH',
                        body: JSON.stringify({ active: btn.dataset.active === 'true' })
                    });
                    loadAdminPassages();
                    loadAdminOverview();
                } catch (err) {
                    showToast(err.message, true);
                }
            });
        });
    } catch (err) {
        showToast(err.message, true);
    }
}

async function saveAdminPassage(e) {
    e.preventDefault();
    const editId = $('#passage-edit-id').value;
    const payload = {
        title: $('#passage-title-input').value.trim(),
        mode: $('#passage-mode-input').value,
        difficulty: $('#passage-diff-input').value,
        text: $('#passage-text-input').value.trim(),
        active: true
    };
    try {
        if (editId) {
            await apiFetch(`/api/admin/passages/${editId}`, { method: 'PUT', body: JSON.stringify(payload) });
            showToast('Passage updated');
        } else {
            await apiFetch('/api/admin/passages', { method: 'POST', body: JSON.stringify(payload) });
            showToast('Passage created');
        }
        resetPassageForm();
        loadAdminPassages();
        loadAdminOverview();
    } catch (err) {
        showToast(err.message, true);
    }
}

function resetPassageForm() {
    $('#passage-edit-id').value = '';
    $('#passage-title-input').value = '';
    $('#passage-text-input').value = '';
    $('#passage-cancel-edit-btn').classList.add('hidden');
}

async function loadAdminRacers() {
    try {
        const list = await apiFetch('/api/admin/racers');
        $('#admin-racers-body').innerHTML = list.map((r) => `
            <tr>
                <td><strong>${esc(r.username)}</strong></td>
                <td>${esc(r.displayName)}</td>
                <td><span class="pill">${esc(r.role)}</span></td>
                <td>${r.totalRaces}</td>
                <td>${r.verifiedRaces}</td>
                <td>${r.flaggedRaces}</td>
                <td><span class="status-badge ${r.enabled ? 'VERIFIED' : 'DISCONNECTED'}">${r.enabled ? 'Enabled' : 'Disabled'}</span></td>
                <td>
                    ${r.role !== 'ADMIN' ? `<button class="btn ${r.enabled ? 'danger' : 'secondary'} small toggle-racer-btn" data-id="${r.id}" data-enabled="${!r.enabled}" type="button">${r.enabled ? 'Disable' : 'Enable'}</button>` : '—'}
                </td>
            </tr>
        `).join('');
        $$('.toggle-racer-btn').forEach((btn) => {
            btn.addEventListener('click', async () => {
                try {
                    await apiFetch(`/api/admin/racers/${btn.dataset.id}/status`, {
                        method: 'PATCH',
                        body: JSON.stringify({ enabled: btn.dataset.enabled === 'true' })
                    });
                    loadAdminRacers();
                } catch (err) {
                    showToast(err.message, true);
                }
            });
        });
    } catch (err) {
        showToast(err.message, true);
    }
}

async function loadAdminRaces() {
    try {
        const list = await apiFetch('/api/admin/races');
        $('#admin-races-body').innerHTML = list.map((r) => `
            <tr>
                <td>#${r.id}</td>
                <td>${esc(r.roomCode)}</td>
                <td><span class="pill">${esc(r.passageMode || '-')}</span></td>
                <td>${esc(r.passageTitle)}</td>
                <td><span class="pill">${esc(r.status)}</span></td>
                <td>${(r.results || []).map((rr) =>
                    `<div>#${rr.position} ${esc(rr.username)}: ${Number(rr.wpm).toFixed(1)} WPM (${Number(rr.accuracy).toFixed(1)}%) ${rr.flagged ? '[FLAGGED]' : ''}</div>`
                ).join('') || '<span class="hint">No results yet</span>'}</td>
            </tr>
        `).join('');
    } catch (err) {
        showToast(err.message, true);
    }
}

// ==================== INITIALIZATION ====================
function bindEvents() {
    $$('.nav-btn').forEach((btn) => btn.addEventListener('click', () => switchView(btn.dataset.view)));
    $('#brand-home').addEventListener('click', () => switchView('arena'));

    $('#guest-form').addEventListener('submit', handleGuest);
    $('#login-form').addEventListener('submit', handleLogin);
    $('#register-form').addEventListener('submit', handleRegister);
    $('#logout-btn').addEventListener('click', handleLogout);

    $('#matchmaking-form').addEventListener('submit', matchmake);
    $('#create-room-form').addEventListener('submit', createRoom);
    $('#join-room-form').addEventListener('submit', joinRoomFormSubmit);
    $('#refresh-rooms-btn').addEventListener('click', loadPublicRooms);

    $('#copy-code-btn').addEventListener('click', async () => {
        if (!state.roomCode) return;
        try {
            await navigator.clipboard.writeText(state.roomCode);
            showToast(`Copied room code ${state.roomCode}`);
        } catch {
            showToast(`Room code: ${state.roomCode}`);
        }
    });
    $('#ready-btn').addEventListener('click', toggleReady);
    $('#start-race-btn').addEventListener('click', startRaceHost);
    $('#leave-room-btn').addEventListener('click', leaveRoom);
    $('#resync-btn').addEventListener('click', resyncRaceState);
    $('#typing-input').addEventListener('input', handleTypingInput);
    $('#typing-input').addEventListener('paste', (e) => {
        e.preventDefault();
        showToast('Pasting is disabled in live typing races.', true);
    });

    $('#race-again-btn').addEventListener('click', async () => {
        const mode = state.room?.passageMode || 'GENERAL';
        await leaveRoom();
        try {
            const room = await apiFetch('/api/rooms/matchmaking', { method: 'POST', body: JSON.stringify({ mode }) });
            enterRoom(room);
        } catch (err) {
            showToast(err.message, true);
        }
    });
    $('#back-hub-btn').addEventListener('click', leaveRoom);

    // Leaderboard
    $$('#lb-window-tabs .tab-pill').forEach((btn) => btn.addEventListener('click', () => {
        $$('#lb-window-tabs .tab-pill').forEach((b) => b.classList.remove('active'));
        btn.classList.add('active');
        state.lbWindow = btn.dataset.window;
        state.lbPage = 0;
        loadLeaderboard();
    }));
    $('#lb-mode-filter').addEventListener('change', (e) => {
        state.lbMode = e.target.value;
        state.lbPage = 0;
        loadLeaderboard();
    });
    $('#lb-refresh-btn').addEventListener('click', loadLeaderboard);
    $('#lb-prev-btn').addEventListener('click', () => { if (state.lbPage > 0) { state.lbPage--; loadLeaderboard(); } });
    $('#lb-next-btn').addEventListener('click', () => { if (state.lbPage + 1 < state.lbTotalPages) { state.lbPage++; loadLeaderboard(); } });

    // Profile
    $('#profile-refresh-btn').addEventListener('click', loadProfile);

    // Admin
    $('#admin-refresh-btn').addEventListener('click', loadAdminAll);
    $$('#admin-subtabs .tab-pill').forEach((btn) => btn.addEventListener('click', () => {
        $$('#admin-subtabs .tab-pill').forEach((b) => b.classList.remove('active'));
        btn.classList.add('active');
        $$('.admin-panel').forEach((p) => p.classList.add('hidden'));
        $(`#admin-tab-${btn.dataset.admintab}`).classList.remove('hidden');
    }));
    $('#admin-flag-filter-btn').addEventListener('click', loadAdminFlags);
    $('#admin-passage-form').addEventListener('submit', saveAdminPassage);
    $('#passage-cancel-edit-btn').addEventListener('click', resetPassageForm);
}

populateModeSelects();
bindEvents();
refreshAuth().then(async () => {
    const savedRoom = sessionStorage.getItem('typerace_room');
    if (savedRoom && state.user?.authenticated) {
        try {
            const room = await apiFetch(`/api/rooms/${encodeURIComponent(savedRoom)}`);
            if (room && room.status !== 'CANCELLED') {
                enterRoom(room);
            } else {
                sessionStorage.removeItem('typerace_room');
            }
        } catch {
            sessionStorage.removeItem('typerace_room');
        }
    }
    const path = window.location.pathname;
    if (path === '/leaderboard') switchView('leaderboard');
    else if (path === '/profile' && state.user?.authenticated) switchView('profile');
    else if (path === '/admin' && state.user?.role === 'ADMIN') switchView('admin');
});
