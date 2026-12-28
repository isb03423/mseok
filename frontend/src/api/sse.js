import { apiUrl, getAccessToken, refreshAccessToken } from './client.js';

const DEFAULT_RETRY_DELAYS = [1000, 2000, 4000, 8000, 15000, 30000];
const STABLE_CONNECTION_MS = 30_000;

/**
 * SSE 텍스트 버퍼에서 완전한 이벤트 블록(\n\n 구분)을 파싱하고 미완성 잔여 문자열을 반환한다.
 */
export function parseSseBuffer(buffer) {
    const normalized = buffer.replaceAll('\r\n', '\n').replaceAll('\r', '\n');
    const blocks = normalized.split('\n\n');
    const remainder = blocks.pop() ?? '';
    const events = [];

    for (const block of blocks) {
        if (!block.trim()) continue;
        let event = 'message';
        let id = '';
        const dataLines = [];

        for (const line of block.split('\n')) {
            if (!line || line.startsWith(':')) continue;
            const colonIndex = line.indexOf(':');
            const field = colonIndex === -1 ? line : line.slice(0, colonIndex);
            let value = colonIndex === -1 ? '' : line.slice(colonIndex + 1);
            if (value.startsWith(' ')) value = value.slice(1);

            if (field === 'event') event = value || 'message';
            else if (field === 'id' && !value.includes('\0')) id = value;
            else if (field === 'data') dataLines.push(value);
        }

        if (dataLines.length > 0 || id) {
            events.push({ id, event, data: dataLines.join('\n') });
        }
    }

    return { events, remainder };
}

/**
 * Authorization: Bearer 헤더와 Last-Event-ID를 지원하는 fetch 기반 SSE 스트림을 연다.
 * 401 만료 시 기존 브라우저 세션 갱신 흐름으로 토큰을 재발급하고, 단절 시 지수 백오프로 재연결한다.
 */
export function openSseStream(
    path,
    {
        initialLastEventId = '',
        onEvent,
        onOpen,
        onError,
        onAuthError,
        onNotFound,
        authenticated = true,
        retryDelays = DEFAULT_RETRY_DELAYS,
        fetchImpl = (...args) => globalThis.fetch(...args),
    } = {},
) {
    let closed = false;
    let attempt = 0;
    let lastEventId = initialLastEventId ? String(initialLastEventId) : '';
    let controller = null;
    let reconnectTimer = null;

    function clearReconnectTimer() {
        if (reconnectTimer !== null) {
            globalThis.clearTimeout(reconnectTimer);
            reconnectTimer = null;
        }
    }

    function scheduleReconnect(error, openedAt) {
        if (closed) return;
        // 응답이 성공해도 직후 종료가 반복되는 연결은 백오프를 유지합니다.
        if (openedAt != null && Date.now() - openedAt >= STABLE_CONNECTION_MS) attempt = 0;
        onError?.(error);
        const delay = retryDelays[Math.min(attempt, retryDelays.length - 1)];
        attempt += 1;
        clearReconnectTimer();
        reconnectTimer = globalThis.setTimeout(() => {
            reconnectTimer = null;
            connect(false);
        }, delay);
    }

    async function connect(retriedAuth) {
        if (closed) return;
        const token = authenticated ? getAccessToken() : null;
        if (authenticated && !token) return;

        controller = new AbortController();
        const { signal } = controller;
        const headers = {
            Accept: 'text/event-stream, application/problem+json',
        };
        if (token) headers.Authorization = `Bearer ${token}`;
        if (lastEventId) {
            headers['Last-Event-ID'] = lastEventId;
        }

        let openedAt;
        try {
            const response = await fetchImpl(authenticated ? apiUrl(path) : path, {
                method: 'GET',
                headers,
                signal,
                cache: 'no-store',
            });

            if (closed || signal.aborted) return;

            if (response.status === 404 && onNotFound) {
                closed = true;
                onNotFound();
                return;
            }

            if (response.status === 401 && authenticated) {
                if (retriedAuth) {
                    closed = true;
                    onAuthError?.(new Error('SSE authentication expired'));
                    return;
                }
                try {
                    const refreshed = await refreshAccessToken(token);
                    if (closed || signal.aborted) return;
                    if (!refreshed) {
                        closed = true;
                        onAuthError?.(new Error('SSE authentication expired'));
                        return;
                    }
                    await connect(true);
                    return;
                } catch (refreshError) {
                    if (closed || signal.aborted) return;
                    closed = true;
                    onAuthError?.(refreshError);
                    return;
                }
            }

            if (response.status === 403) {
                closed = true;
                onAuthError?.(new Error('SSE access denied'));
                return;
            }

            if (!response.ok || !response.body) {
                scheduleReconnect(new Error(`SSE connection failed (${response.status})`));
                return;
            }

            openedAt = Date.now();
            onOpen?.();

            const reader = response.body.getReader();
            const decoder = new TextDecoder('utf-8');
            let buffer = '';

            try {
                while (!closed && !signal.aborted) {
                    const { value, done } = await reader.read();
                    if (done || closed || signal.aborted) break;
                    buffer += decoder.decode(value, { stream: true });
                    const parsed = parseSseBuffer(buffer);
                    buffer = parsed.remainder;
                    for (const event of parsed.events) {
                        if (closed || signal.aborted) break;
                        if (event.id) lastEventId = event.id;
                        onEvent?.(event);
                    }
                }
            } finally {
                reader.releaseLock();
            }

            if (!closed && !signal.aborted) {
                scheduleReconnect(new Error('SSE stream ended'), openedAt);
            }
        } catch (error) {
            if (closed || signal.aborted || error?.name === 'AbortError') return;
            scheduleReconnect(error, openedAt);
        }
    }

    connect(false);

    return {
        setLastEventId(id) {
            if (id !== null && id !== undefined && id !== '') {
                lastEventId = String(id);
            }
        },
        close() {
            closed = true;
            clearReconnectTimer();
            controller?.abort();
            controller = null;
        },
    };
}
