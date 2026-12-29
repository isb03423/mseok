import { flushPromises, mount } from '@vue/test-utils';
import { expect, it, vi } from 'vitest';

import { api } from '../api/client.js';
import { getData, postData } from '../api/operations.js';
import HubCameraStream from '../components/HubCameraStream.vue';

vi.mock('../api/operations.js', () => ({ getData: vi.fn(), postData: vi.fn() }));
vi.mock('../api/client.js', () => ({ api: { post: vi.fn() }, apiMessage: vi.fn() }));

function mockStatusStream() {
    let controller;
    const fetchBoxes = vi.fn().mockImplementation(async () => ({
        ok: true,
        body: new ReadableStream({ start(value) { controller = value; } }),
    }));
    vi.stubGlobal('fetch', fetchBoxes);
    return {
        fetchBoxes,
        push(status) {
            controller.enqueue(new TextEncoder().encode(`data: ${JSON.stringify(status)}\n\n`));
        },
        expire() {
            controller.enqueue(new TextEncoder().encode('event: expired\ndata: {}\n\n'));
        },
        end() { controller.close(); },
    };
}

// 탐지 좌표가 없는 카메라도 영상 연결 버튼에서만 원본 영상을 받아 재생하고 닫을 수 있습니다.
it('MJPEG 영상 연결을 요청하고 이미지 수신을 종료한다', async () => {
    vi.mocked(postData).mockClear();
    const url = 'https://camera.example.test/live.mjpg';
    vi.mocked(getData).mockResolvedValue({ cameras: [{ cameraId: 1, cameraName: '합성 테스트 카메라', streamType: 'MJPEG' }] });
    vi.mocked(postData).mockResolvedValue({ playbackUrl: url });
    const screen = mount(HubCameraStream, { props: { facilityId: 1 } });
    try {
        expect(postData).not.toHaveBeenCalled();
        await screen.get('button').trigger('click');
        await flushPromises();
        await screen.get('select').setValue('1');
        await screen.get('button').trigger('click');
        await flushPromises();
        expect(postData).toHaveBeenCalledExactlyOnceWith('/hub/cameras/1/live-sessions?protocol=MJPEG');
        const image = screen.get('img[alt="현장 실시간 영상"]');
        expect(image.attributes('src')).toBe(url);

        await screen.findAll('button').find((button) => button.text() === '영상 닫기').trigger('click');
        expect(screen.find('img[alt="현장 실시간 영상"]').exists()).toBe(false);
        expect(image.element.hasAttribute('src')).toBe(false);
    } finally {
        screen.unmount();
    }
});

// 초음파 감지 이벤트가 없을 때 수동 인식 경로도 그대로 동작하는지 확인합니다.
it.each([false, true])('처리 영상 여부(%s)에 맞게 탐지 박스를 표시하고 수동으로 인식한다', async (annotated) => {
    vi.mocked(api.post).mockClear();
    const url = 'https://camera.example.test/live.mjpg';
    const overlayUrl = 'https://camera.example.test/detections.sse';
    const statusStream = mockStatusStream();
    vi.mocked(getData).mockResolvedValue({ cameras: [{ cameraId: 1, cameraName: '라즈베리파이', streamType: 'MJPEG' }] });
    vi.mocked(postData).mockResolvedValue({ playbackUrl: url, overlayUrl, annotated });
    const result = { recognitionId: 17, recognitionStatus: 'SUCCESS', plateNumber: '00가0000' };
    let finishRecognition;
    vi.mocked(api.post).mockReturnValue(new Promise((resolve) => { finishRecognition = resolve; }));
    const screen = mount(HubCameraStream, { props: { facilityId: 1 } });
    try {
        await screen.get('button').trigger('click');
        await flushPromises();
        await screen.get('select').setValue('1');
        await screen.get('button').trigger('click');
        await flushPromises();
        statusStream.push({ width: 640, height: 480, boxes: [[160, 120, 320, 240]] });
        await flushPromises();

        expect(postData).toHaveBeenLastCalledWith('/hub/cameras/1/live-sessions?protocol=MJPEG');
        expect(screen.get('img[alt="현장 실시간 영상"]').attributes('src')).toBe(url);
        const box = screen.findAll('[data-plate-box]')[0];
        expect(Boolean(box)).toBe(!annotated);
        expect(box?.element.style.left).toBe(annotated ? undefined : '25%');
        expect(box?.element.style.width).toBe(annotated ? undefined : '25%');
        expect(screen.text()).toContain(annotated ? '번호판 탐지 영상' : '현장 영상');
        expect(api.post).not.toHaveBeenCalled();

        const recognize = screen.findAll('button').find((button) => button.text() === '번호판 인식');
        await recognize.trigger('click');
        expect(recognize.element.disabled).toBe(true);
        expect(recognize.text()).toBe('번호판 인식 중…');
        expect(api.post).toHaveBeenCalledExactlyOnceWith('/hub/cameras/1/plate-recognitions', undefined,
            { params: { facilityId: 1 }, signal: expect.any(AbortSignal) });
        expect(screen.get('img[alt="현장 실시간 영상"]').attributes('src')).toBe(url);
        finishRecognition({ data: result });
        await flushPromises();
        expect(screen.emitted('recognized')).toEqual([[result]]);
        expect(recognize.element.disabled).toBe(false);

        const failure = { recognitionId: 18, recognitionStatus: 'FAIL', plateNumber: null };
        vi.mocked(api.post).mockResolvedValue({ data: failure });
        await recognize.trigger('click');
        await flushPromises();
        const uncertain = { recognitionId: 19, recognitionStatus: 'LOW_CONFIDENCE', plateNumber: '00가0000' };
        vi.mocked(api.post).mockResolvedValue({ data: uncertain });
        await recognize.trigger('click');
        await flushPromises();
        expect(screen.emitted('recognized')).toEqual([[result], [failure], [uncertain]]);

        await screen.findAll('button').find((button) => button.text() === '영상 닫기').trigger('click');
        expect(screen.find('img').exists()).toBe(false);
        expect(screen.find('[data-plate-box]').exists()).toBe(false);
        expect(statusStream.fetchBoxes).toHaveBeenCalledTimes(1);
        expect(statusStream.fetchBoxes.mock.calls[0][1].headers.Authorization).toBeUndefined();
        expect(statusStream.fetchBoxes.mock.calls[0][1].signal.aborted).toBe(true);
    } finally {
        screen.unmount();
        vi.unstubAllGlobals();
    }
});

it('거리 감지의 OCR 결과가 준비되면 수동 인식과 같은 API로 감지당 한 번 결과를 받는다', async () => {
    const first = '1'.repeat(32);
    const second = '2'.repeat(32);
    let recognitionTriggerId = first;
    let recognitionReady = false;
    let ultrasonic = { status: 'AVAILABLE', distanceM: 0.15, detected: true };
    const statusStream = mockStatusStream();
    async function sendStatus() {
        statusStream.push({ width: 640, height: 480, boxes: [], recognitionTriggerId, recognitionReady, ultrasonic });
        await flushPromises();
    }
    vi.mocked(getData).mockResolvedValue({ cameras: [{ cameraId: 1, cameraName: '테스트 카메라' }] });
    vi.mocked(postData).mockResolvedValue({
        playbackUrl: 'https://camera.example.test/live.mjpg',
        overlayUrl: 'https://camera.example.test/detections.sse',
        annotated: true,
    });
    vi.mocked(api.post).mockClear();
    const result = { recognitionId: 20, recognitionStatus: 'SUCCESS', plateNumber: '00가0000' };
    const failure = { recognitionId: 21, recognitionStatus: 'FAIL', plateNumber: null };
    vi.mocked(api.post).mockResolvedValueOnce({ data: result }).mockResolvedValueOnce({ data: failure });
    const screen = mount(HubCameraStream, { props: { facilityId: 1, recognitionBlocked: true } });
    try {
        await screen.get('button').trigger('click');
        await flushPromises();
        await screen.get('select').setValue('1');
        await screen.get('button').trigger('click');
        await flushPromises();
        await sendStatus();
        expect(api.post).not.toHaveBeenCalled();
        expect(screen.get('[data-ultrasonic-distance]').text()).toBe('15.0 cm');
        expect(screen.get('[data-ultrasonic-status]').text()).toBe('감지 중');

        await screen.setProps({ recognitionBlocked: false });
        await sendStatus();
        expect(screen.findAll('button').find((button) => button.text() === '번호판 인식 중…').element.disabled).toBe(true);
        expect(api.post).not.toHaveBeenCalled();

        recognitionReady = true;
        await sendStatus();
        await sendStatus();
        expect(api.post).toHaveBeenCalledExactlyOnceWith('/hub/cameras/1/plate-recognitions', undefined,
            { params: { facilityId: 1, triggerId: first }, signal: expect.any(AbortSignal) });
        expect(screen.emitted('recognized')).toEqual([[result]]);

        recognitionTriggerId = second;
        ultrasonic = { status: 'AVAILABLE', distanceM: 0.25, detected: false };
        await sendStatus();
        expect(api.post).toHaveBeenCalledTimes(1);
        expect(screen.get('[data-ultrasonic-distance]').text()).toBe('25.0 cm');
        expect(screen.get('[data-ultrasonic-status]').text()).toBe('범위 밖');
        ultrasonic = { status: 'AVAILABLE', distanceM: 0.15, detected: true };
        await screen.setProps({ recognitionBlocked: true });
        await sendStatus();
        expect(api.post).toHaveBeenCalledTimes(1);
        await screen.setProps({ recognitionBlocked: false });
        await sendStatus();
        expect(api.post).toHaveBeenNthCalledWith(2, '/hub/cameras/1/plate-recognitions', undefined,
            { params: { facilityId: 1, triggerId: second }, signal: expect.any(AbortSignal) });
        expect(screen.emitted('recognized')).toEqual([[result], [failure]]);
        ultrasonic = { status: 'OFFLINE', distanceM: null, detected: false };
        await sendStatus();
        expect(screen.get('[data-ultrasonic-distance]').text()).toBe('—');
        expect(screen.get('[data-ultrasonic-status]').text()).toBe('센서 연결 실패');
        expect(api.post).toHaveBeenCalledTimes(2);
        expect(statusStream.fetchBoxes).toHaveBeenCalledTimes(1);
        // 만료 후 새 세션을 받지 못하면 사용자가 직접 재연결할 수 있어야 합니다.
        vi.mocked(postData).mockRejectedValueOnce(new Error('offline'));
        statusStream.expire();
        await flushPromises();
        expect(screen.get('[data-ultrasonic-status]').text()).toBe('영상 다시 연결 필요');
        expect(statusStream.fetchBoxes.mock.calls[0][1].signal.aborted).toBe(true);
    } finally {
        screen.unmount();
        vi.unstubAllGlobals();
    }
});

it('SSE 단절 시 재연결하고 만료된 세션에서는 재시도를 종료한다', async () => {
    vi.useFakeTimers();
    const statusStream = mockStatusStream();
    vi.mocked(getData).mockResolvedValue({ cameras: [{ cameraId: 1, cameraName: '테스트 카메라' }] });
    vi.mocked(postData).mockResolvedValue({
        playbackUrl: 'https://camera.example.test/live.mjpg',
        overlayUrl: 'https://camera.example.test/detections.sse',
        annotated: true,
    });
    const screen = mount(HubCameraStream, { props: { facilityId: 1 } });
    try {
        await screen.get('button').trigger('click');
        await flushPromises();
        await screen.get('select').setValue('1');
        await screen.get('button').trigger('click');
        await flushPromises();
        const reading = { ultrasonic: { status: 'AVAILABLE', distanceM: 0.25, detected: false } };
        statusStream.push(reading);
        await flushPromises();
        expect(screen.get('[data-ultrasonic-distance]').text()).toBe('25.0 cm');

        statusStream.end();
        await flushPromises();
        expect(screen.get('[data-ultrasonic-status]').text()).toBe('센서 연결 실패');
        await vi.advanceTimersByTimeAsync(1000);
        expect(statusStream.fetchBoxes).toHaveBeenCalledTimes(2);
        statusStream.push(reading);
        await flushPromises();
        expect(screen.get('[data-ultrasonic-distance]').text()).toBe('25.0 cm');

        statusStream.fetchBoxes.mockResolvedValueOnce({ ok: false, status: 404 });
        statusStream.end();
        await flushPromises();
        await vi.advanceTimersByTimeAsync(2000);
        expect(screen.get('[data-ultrasonic-status]').text()).toBe('영상 다시 연결 필요');
        await vi.advanceTimersByTimeAsync(30000);
        expect(statusStream.fetchBoxes).toHaveBeenCalledTimes(3);
    } finally {
        screen.unmount();
        vi.useRealTimers();
        vi.unstubAllGlobals();
    }
});

it('자동 연결 화면은 첫 번째 카메라를 선택하고 영상 재생 실패 시에만 재연결할 수 있다', async () => {
    vi.mocked(getData).mockClear();
    vi.mocked(postData).mockClear();
    vi.mocked(getData).mockResolvedValue({
        cameras: [
            { cameraId: 1, cameraName: '입구 카메라', streamType: 'MJPEG' },
            { cameraId: 2, cameraName: '출구 카메라', streamType: 'MJPEG' },
        ],
    });
    vi.mocked(postData)
        .mockResolvedValueOnce({ playbackUrl: 'https://camera.example.test/cam1.mjpg' })
        .mockResolvedValueOnce({ playbackUrl: 'https://camera.example.test/cam1-reconnected.mjpg' });

    const screen = mount(HubCameraStream, { props: { facilityId: 1, autoConnect: true } });
    try {
        const reconnect = () => screen.findAll('button').find((button) => button.text() === '재연결');
        await flushPromises();
        expect(getData).toHaveBeenCalledExactlyOnceWith('/hub/camera-streams', { facilityId: 1 }, expect.any(AbortSignal));
        expect(postData).toHaveBeenNthCalledWith(1, '/hub/cameras/1/live-sessions?protocol=MJPEG');
        expect(screen.find('select').exists()).toBe(false);
        expect(screen.text()).not.toContain('영상 연결');
        expect(screen.text()).not.toContain('영상 닫기');
        expect(reconnect()).toBeUndefined();
        expect(screen.get('img[alt="현장 실시간 영상"]').attributes('src')).toBe('https://camera.example.test/cam1.mjpg');

        await screen.get('img').trigger('error');
        expect(reconnect()).toBeDefined();
        await reconnect().trigger('click');
        await flushPromises();
        expect(postData).toHaveBeenNthCalledWith(2, '/hub/cameras/1/live-sessions?protocol=MJPEG');
        expect(screen.get('img[alt="현장 실시간 영상"]').attributes('src')).toBe('https://camera.example.test/cam1-reconnected.mjpg');
        expect(reconnect()).toBeUndefined();
        expect(postData).toHaveBeenCalledTimes(2);
    } finally {
        screen.unmount();
    }
});

it('자동 영상 연결 요청이 실패해도 재연결 버튼으로 다시 요청할 수 있다', async () => {
    vi.mocked(getData).mockResolvedValue({ cameras: [{ cameraId: 1, cameraName: '합성 카메라' }] });
    vi.mocked(postData).mockClear();
    vi.mocked(postData).mockRejectedValueOnce(new Error('offline'))
        .mockResolvedValueOnce({ playbackUrl: 'https://camera.example.test/live.mjpg' });
    const screen = mount(HubCameraStream, { props: { facilityId: 1, autoConnect: true } });
    try {
        await flushPromises();
        const retry = screen.findAll('button').find((button) => button.text() === '재연결');
        expect(retry).toBeDefined();
        await retry.trigger('click');
        await flushPromises();
        expect(postData).toHaveBeenCalledTimes(2);
        expect(screen.get('img[alt="현장 실시간 영상"]').attributes('src')).toBe('https://camera.example.test/live.mjpg');
        expect(screen.findAll('button').some((button) => button.text() === '재연결')).toBe(false);
    } finally {
        screen.unmount();
    }
});

it('등록된 카메라가 없어도 재조회할 수 있으며 첫 프레임이 도착하지 않으면 다시 재연결한다', async () => {
    vi.useFakeTimers();
    vi.mocked(getData).mockResolvedValueOnce({ cameras: [] })
        .mockResolvedValue({ cameras: [{ cameraId: 1, cameraName: '합성 카메라' }] });
    vi.mocked(postData).mockResolvedValue({ playbackUrl: 'https://camera.example.test/live.mjpg' });
    const screen = mount(HubCameraStream, { props: { facilityId: 1, autoConnect: true } });
    try {
        const reconnect = () => screen.findAll('button').find((button) => button.text() === '재연결');
        await flushPromises();
        expect(screen.text()).toContain('등록된 카메라가 없습니다.');
        expect(reconnect()).toBeDefined();
        await reconnect().trigger('click');
        await flushPromises();
        expect(reconnect()).toBeUndefined();
        await vi.advanceTimersByTimeAsync(8000);
        expect(reconnect()).toBeDefined();
    } finally {
        screen.unmount();
        vi.useRealTimers();
    }
});

it('자동 연결 중 상태가 끊기거나 영상이 멈추거나 세션이 만료되면 재연결 버튼이 표시된다', async () => {
    vi.useFakeTimers();
    const statusStream = mockStatusStream();
    vi.mocked(getData).mockResolvedValue({ cameras: [{ cameraId: 1, cameraName: '합성 카메라' }] });
    vi.mocked(postData).mockResolvedValue({ playbackUrl: 'https://camera.example.test/live.mjpg',
        overlayUrl: 'https://camera.example.test/detections.sse', annotated: true });
    const screen = mount(HubCameraStream, { props: { facilityId: 1, autoConnect: true } });
    try {
        const reconnect = () => screen.findAll('button').find((button) => button.text() === '재연결');
        const reading = { videoStalled: false, ultrasonic: { status: 'AVAILABLE', distanceM: 0.25, detected: false } };
        await flushPromises();
        expect(reconnect()).toBeUndefined();
        statusStream.push(reading);
        await flushPromises();
        expect(reconnect()).toBeUndefined();

        await vi.advanceTimersByTimeAsync(5000);
        expect(reconnect()).toBeDefined();
        statusStream.push(reading);
        await flushPromises();
        expect(reconnect()).toBeUndefined();

        statusStream.push({ ...reading, videoStalled: true });
        await flushPromises();
        expect(reconnect()).toBeDefined();
        statusStream.push(reading);
        await flushPromises();
        expect(reconnect()).toBeDefined();
        await reconnect().trigger('click');
        await flushPromises();
        expect(reconnect()).toBeUndefined();
        statusStream.push(reading);
        await flushPromises();
        vi.mocked(postData).mockRejectedValueOnce(new Error('offline'));
        statusStream.expire();
        await flushPromises();
        expect(reconnect()).toBeDefined();
    } finally {
        screen.unmount();
        vi.useRealTimers();
        vi.unstubAllGlobals();
    }
});

// 시청 중에는 영상과 센서 주소를 함께 교체하고 화면을 떠나면 다음 갱신을 취소합니다.
it('만료 30초 전에 갱신하고 새 세션의 조기 만료에도 다시 연결한다', async () => {
    vi.useFakeTimers();
    const status = mockStatusStream();
    vi.mocked(getData).mockResolvedValue({ cameras: [{ cameraId: 1 }] });
    vi.mocked(postData).mockClear().mockImplementation(async () => {
        const base = 'https://camera.example.test/' + postData.mock.calls.length;
        return {
            playbackUrl: base + '/live.mjpg',
            overlayUrl: base + '/status.sse',
            expiresAt: new Date(Date.now() + 600000).toISOString(),
        };
    });
    const screen = mount(HubCameraStream, { props: { autoConnect: true, facilityId: 1 } });
    try {
        await flushPromises();
        await vi.advanceTimersByTimeAsync(569999);
        expect(postData).toHaveBeenCalledTimes(1);
        await vi.advanceTimersByTimeAsync(1);
        expect(screen.get('img').attributes('src')).toContain('/2/live.mjpg');
        expect(status.fetchBoxes.mock.calls[1][0]).toContain('/2/status.sse');
        status.expire();
        await flushPromises();
        expect(screen.get('img').attributes('src')).toContain('/3/live.mjpg');
        screen.unmount();
        await vi.advanceTimersByTimeAsync(600000);
        expect(postData).toHaveBeenCalledTimes(3);
    } finally {
        if (screen.exists()) screen.unmount();
        vi.useRealTimers();
        vi.unstubAllGlobals();
    }
});

it('자동 연결 요청 도중 화면을 닫아도 늦게 도착한 응답으로 상태를 갱신하지 않는다', async () => {
    vi.mocked(postData).mockClear();
    const pendingSession = Promise.withResolvers();
    vi.mocked(getData).mockResolvedValue({ cameras: [{ cameraId: 1, cameraName: '입구 카메라', streamType: 'MJPEG' }] });
    vi.mocked(postData).mockReturnValueOnce(pendingSession.promise);

    const screen = mount(HubCameraStream, { props: { facilityId: 1, autoConnect: true } });
    await flushPromises();
    expect(postData).toHaveBeenCalledExactlyOnceWith('/hub/cameras/1/live-sessions?protocol=MJPEG');

    screen.unmount();
    pendingSession.resolve({ playbackUrl: 'https://camera.example.test/cam1.mjpg' });
    await flushPromises();
});
