import { flushPromises, mount } from '@vue/test-utils';
import { expect, it, vi } from 'vitest';

import { api } from '../api/client.js';
import { getData, postData } from '../api/operations.js';
import HubCameraStream from '../components/HubCameraStream.vue';

const player = vi.hoisted(() => ({ on: vi.fn(), loadSource: vi.fn(), attachMedia: vi.fn(), destroy: vi.fn() }));

vi.mock('../api/operations.js', () => ({ getData: vi.fn(), postData: vi.fn() }));
vi.mock('../api/client.js', () => ({ api: { post: vi.fn() }, apiMessage: vi.fn() }));
vi.mock('hls.js', () => ({
    default: class Hls {
        static Events = { ERROR: 'hlsError' };
        static isSupported = () => true;

        constructor() {
            Object.assign(this, player);
        }
    },
}));

// 브라우저가 HLS를 지원한다고 응답해도 전용 플레이어로 연결하고, 닫을 때 요청을 중단합니다.
it('HLS 현장 영상을 재생 막대 없이 연결하고 닫는다', async () => {
    const nativeSupport = vi.spyOn(HTMLMediaElement.prototype, 'canPlayType').mockReturnValue('maybe');
    const url = 'https://camera.example.test/live/index.m3u8';
    vi.mocked(getData).mockResolvedValue({ cameras: [{ cameraId: 1, cameraName: '합성 테스트 카메라' }] });
    vi.mocked(postData).mockResolvedValue({ playbackUrl: url });
    const screen = mount(HubCameraStream, { props: { facilityId: 1 } });
    try {
        expect(player.loadSource).not.toHaveBeenCalled();
        await screen.get('button').trigger('click');
        await flushPromises();
        await screen.get('select').setValue('1');
        await screen.get('button').trigger('click');
        await flushPromises();
        await vi.dynamicImportSettled();

        const video = screen.get('video').element;
        expect(video.autoplay).toBe(true);
        expect(video.muted).toBe(true);
        expect(video.controls).toBe(false);
        expect(player.loadSource).toHaveBeenCalledWith(url);
        expect(player.attachMedia).toHaveBeenCalledWith(video);

        await screen.findAll('button').find((button) => button.text() === '영상 닫기').trigger('click');
        expect(screen.find('video').exists()).toBe(false);
        expect(player.destroy).toHaveBeenCalledTimes(1);
    } finally {
        screen.unmount();
        nativeSupport.mockRestore();
    }
});

// MJPEG 위에 좌표를 그리고 버튼을 누를 때만 OCR 요청과 결과 전달이 일어나는지 확인합니다.
it('MJPEG 영상 위에 YOLO 좌표를 표시하고 버튼으로만 번호판을 인식한다', async () => {
    const url = 'https://camera.example.test/live.mjpg';
    const overlayUrl = 'https://camera.example.test/detections.json';
    const fetchBoxes = vi.fn().mockResolvedValue({
        ok: true,
        json: async () => ({ width: 640, height: 480, boxes: [[160, 120, 320, 240]] }),
    });
    vi.stubGlobal('fetch', fetchBoxes);
    vi.mocked(getData).mockResolvedValue({ cameras: [{ cameraId: 1, cameraName: '라즈베리파이', streamType: 'MJPEG' }] });
    vi.mocked(postData).mockResolvedValue({ playbackUrl: url, overlayUrl });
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

        expect(postData).toHaveBeenLastCalledWith('/hub/cameras/1/live-sessions?protocol=MJPEG');
        expect(screen.get('img[alt="현장 실시간 영상"]').attributes('src')).toBe(url);
        expect(screen.find('video').exists()).toBe(false);
        expect(screen.get('[data-plate-box]').element.style.left).toBe('25%');
        expect(screen.get('[data-plate-box]').element.style.width).toBe('25%');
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

        await screen.findAll('button').find((button) => button.text() === '영상 닫기').trigger('click');
        expect(screen.find('img').exists()).toBe(false);
        expect(screen.find('[data-plate-box]').exists()).toBe(false);
        expect(fetchBoxes.mock.calls[0][1].signal.aborted).toBe(true);
    } finally {
        screen.unmount();
        vi.unstubAllGlobals();
    }
});
