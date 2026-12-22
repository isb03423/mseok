import { openSseStream } from './sse.js';
import { getAccessToken } from './client.js';

// Web Locks로 대표 탭을 하나만 선택하고 BroadcastChannel로 필요한 갱신 신호를 전달합니다.
export function openSharedSseStream(path, scope, { forwardEvent, onSharedEvent, onSharedOpen, ...options }) {
    if (!scope || !globalThis.navigator?.locks || !globalThis.BroadcastChannel
        || (options.authenticated !== false && !getAccessToken())) {
        return openSseStream(path, options);
    }

    const name = 'bionex:sse:' + scope;
    let closed = false;
    let lastEventId = options.initialLastEventId ?? '';
    let active;

    function stop() {
        const run = active;
        active = undefined;
        if (!run) return;
        run.controller?.abort();
        run.connection?.close();
        run.channel?.close();
        run.release?.();
    }

    function close() {
        closed = true;
        stop();
        globalThis.removeEventListener('pagehide', stop);
        globalThis.removeEventListener('pageshow', start);
    }

    function start() {
        if (closed || active) return;
        let channel;
        try {
            channel = new BroadcastChannel(name);
        } catch {
            active = { connection: openSseStream(path, { ...options, initialLastEventId: lastEventId }) };
            return;
        }
        const run = { channel, controller: new AbortController(), state: 'connecting', leader: false };
        active = run;

        function publishState(state) {
            run.state = state;
            channel.postMessage({ type: 'state', state });
        }

        channel.onmessage = ({ data }) => {
            if (!data || active !== run) return;
            if (run.leader) {
                if (data.type === 'hello') publishState(run.state);
                return;
            }
            if (data.type === 'state' && data.state !== run.state) {
                run.state = data.state;
                if (data.state === 'open') (onSharedOpen ?? options.onOpen)?.();
                if (data.state === 'error') options.onError?.(new Error('Shared SSE connection failed'));
            } else if (data.type === 'event' && data.event && typeof data.event.event === 'string') {
                (onSharedEvent ?? options.onEvent)?.(data.event);
            }
        };
        channel.postMessage({ type: 'hello' });

        // 탭이 닫히거나 다른 화면으로 이동하면 잠금을 해제하여 대기 중인 탭이 연결을 이어받습니다.
        navigator.locks.request(name, { signal: run.controller.signal }, async () => {
            if (active !== run) return;
            if (options.authenticated !== false && !getAccessToken()) {
                close();
                options.onAuthError?.(new Error('SSE authentication expired'));
                return;
            }
            run.leader = true;
            publishState('connecting');
            const lifetime = new Promise((resolve) => { run.release = resolve; });
            run.connection = openSseStream(path, {
                ...options,
                initialLastEventId: lastEventId,
                onOpen() {
                    publishState('open');
                    options.onOpen?.();
                },
                onError(error) {
                    publishState('error');
                    options.onError?.(error);
                },
                onAuthError(error) {
                    close();
                    options.onAuthError?.(error);
                },
                onNotFound: options.onNotFound && (() => {
                    close();
                    options.onNotFound();
                }),
                onEvent(event) {
                    if (event.id) lastEventId = event.id;
                    const forwarded = forwardEvent?.(event);
                    if (forwarded) channel.postMessage({ type: 'event', event: forwarded });
                    options.onEvent?.(event);
                },
            });
            await lifetime;
        }).catch(() => {
            if (active !== run) return;
            stop();
            active = { connection: openSseStream(path, { ...options, initialLastEventId: lastEventId }) };
        });
    }

    globalThis.addEventListener('pagehide', stop);
    globalThis.addEventListener('pageshow', start);
    start();

    return {
        setLastEventId(id) {
            if (id == null || id === '') return;
            lastEventId = String(id);
            active?.connection?.setLastEventId(id);
        },
        close,
    };
}
