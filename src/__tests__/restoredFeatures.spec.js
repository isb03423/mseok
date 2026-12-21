import { stubKakaoMaps } from './kakaoMapsStub.js'
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import * as operations from '../api/operations.js'
import * as sse from '../api/sse.js'
import { CONSOLE_MENU_KEY } from '../api/consoleMenus.js'
import { api } from '../api/client.js';
import * as feedback from '../utils/feedback.js';
import AdminConsoleHeader from '../components/AdminConsoleHeader.vue';
import AdminFacilityStatus from '../components/AdminFacilityStatus.vue'
import AdminVehicleRegistration from '../components/AdminVehicleRegistration.vue';
import AdminVehicleVisits from '../components/AdminVehicleVisits.vue';
import ApiQueryStatus from '../components/ApiQueryStatus.vue';
import AppDataTable from '../components/AppDataTable.vue';
import { ElTableColumn } from 'element-plus';
import ConsoleChart from '../components/ConsoleChart.vue';
import HubCameraStream from '../components/HubCameraStream.vue';
import KakaoMap from '../components/KakaoMap.vue'
import AdminConsole from '../layouts/AdminConsole.vue'
import AdminBiosecurityStatsView from '../views/AdminBiosecurityStatsView.vue'
import AdminCheckpointsView from '../views/AdminCheckpointsView.vue'
import AdminDisinfectionFacilitiesView from '../views/AdminDisinfectionFacilitiesView.vue'
import AdminGpsMonitoring from '../views/AdminGpsMonitoring.vue'
import AdminOverviewView from '../views/AdminOverviewView.vue'
import AdminVehicleTracksView from '../views/AdminVehicleTracksView.vue'
import HubDetectionsView from '../views/HubDetectionsView.vue';
import HubPlateRecognitionView from '../views/HubPlateRecognitionView.vue';
import { layoutFacilityMarkers } from '../utils/facilityMarkerLayout.js'

beforeEach(() => {
    vi.stubEnv('VITE_API_MODE', 'api')
    stubKakaoMaps()
})
afterEach(() => {
    vi.useRealTimers()
    vi.restoreAllMocks()
    vi.unstubAllGlobals()
    vi.unstubAllEnvs()
})

describe('API 연동 화면의 기존 조작', () => {
    it('거점 종합현황의 24시간 추이와 실제 필증 정보를 시연 화면과 같은 표 및 배지로 표시한다', async () => {
        vi.spyOn(operations, 'loadDashboard').mockResolvedValue({
            kpi: { todayEntries: 12, entriesDiff: 2, todayCertificates: 10, certificatesDiff: 1,
                complianceRate: 90, complianceRateDiff: 2, suspectedCount: 2, suspectedDiff: 1 },
            dailyProcessingBreakdown: { fulfilledCount: 10, needsCheckCount: 1, unfulfilledCount: 1 },
            hourlyTrend: Array.from({ length: 24 }, (_, hour) => ({ hour, entryCount: hour === 8 ? 12 : 0 })),
            recentDisinfections: [
                { disinfectionId: 1, plateNumber: '합성 차량 A', vehicleType: 'VT01',
                    completedAt: '2026-12-18T08:30:00+09:00', certificateNo: 'TEST-CERTIFICATE-20261218-00001' },
                { disinfectionId: 2, plateNumber: '합성 차량 B', vehicleType: 'VT01',
                    completedAt: '2026-12-18T08:00:00+09:00', certificateNo: null },
            ],
            recentViolations: [
                { violationId: 1, plateNumber: '합성 차량 C', detectedAt: '2026-12-18T08:30:00+09:00',
                    violationType: 'NO_RECORD', reviewStatus: 'PENDING' },
            ],
        })
        vi.spyOn(operations, 'loadNotifications').mockResolvedValue({ items: [], unreadCount: 0 })
        const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/', component: { template: '<div />' } }] })
        await router.push('/')
        sessionStorage.removeItem(CONSOLE_MENU_KEY)
        const screen = mount(AdminConsole, {
            props: { account: { name: '합성 거점 관리자', role: 'HUB_ADMIN' } },
            global: { plugins: [router], stubs: { ConsoleChart: true }, provide: { 'app-theme': { isDark: false } } },
        })
        await flushPromises()
        await vi.dynamicImportSettled()
        const overview = screen.get('.hub-overview')
        expect(overview.findAll('.hub-overview__grid > .overview-card')).toHaveLength(4)
        expect(overview.get('.hub-hourly').attributes('aria-label')).toContain('08시 12대')
        expect(overview.get('.hub-hourly').attributes('aria-label')).toContain('23시 0대')
        const rows = overview.findAll('[aria-label="최근 차량 소독 이력"] tbody tr')
        expect(rows[0].text()).toContain('발급완료')
        expect(rows[0].get('[title="TEST-CERTIFICATE-20261218-00001"]').exists()).toBe(true)
        expect(rows[1].get('.hub-tone--failed').text()).toBe('미발급')
        expect(overview.get('[aria-label="최근 방역 미이행 의심 차량"] .hub-tone--failed').text()).toBe('확인 필요')
        screen.unmount()
    })

    it('API 방역통계도 일·주별 7개와 월별 12개 구간을 요청하고 빈 데이터에서도 카드를 유지한다', async () => {
        vi.setSystemTime(new Date('2026-12-18T03:00:00Z'))
        const request = vi.spyOn(operations, 'getData').mockResolvedValue({
            kpi: { entryCount: 0, certificateCount: 0, complianceRate: 0, suspectedCount: 0 },
            periodTrend: [], regionStats: [],
            complianceBreakdown: { fulfilledCount: 0, needsCheckCount: 0, unfulfilledCount: 0 },
        })
        const screen = mount(AdminBiosecurityStatsView, { global: { stubs: { ConsoleChart: true } } })
        await flushPromises()
        expect(request).toHaveBeenCalledWith('/admin/biosecurity-statistics', expect.objectContaining({
            granularity: 'MONTHLY', fromDate: '2026-01-01', toDate: '2026-12-18',
        }), expect.any(AbortSignal))
        expect(screen.findAll('.biosecurity-stats__kpis .overview-kpi')).toHaveLength(4)
        expect(screen.findAll('.biosecurity-stats__row .overview-card')).toHaveLength(4)
        expect(screen.get('.biosecurity-stats__empty').text()).toContain('데이터가 없습니다.')
        expect(screen.findAll('.biosecurity-stats__table tbody tr')).toHaveLength(17)
        await screen.findAll('.biosecurity-stats__periods button')[1].trigger('click')
        await flushPromises()
        expect(request).toHaveBeenLastCalledWith('/admin/biosecurity-statistics', expect.objectContaining({
            granularity: 'WEEKLY', fromDate: '2026-11-02', toDate: '2026-12-18',
        }), expect.any(AbortSignal))
        await screen.findAll('.biosecurity-stats__periods button')[0].trigger('click')
        await flushPromises()
        expect(request).toHaveBeenLastCalledWith('/admin/biosecurity-statistics', expect.objectContaining({
            granularity: 'DAILY', fromDate: '2026-12-12', toDate: '2026-12-18',
        }), expect.any(AbortSignal))
        screen.unmount()
    })

    it('통합 관리자만 필증을 해제하고 다른 출입 건을 선택하면 다시 마스킹한다', async () => {
        const request = vi.spyOn(api, 'get').mockImplementation(async (path) => ({
            code: 'SUCCESS',
            data: path.endsWith('/visits') ? {
                items: [72, 73].map((certificateId) => ({
                    entryId: certificateId, plateNumber: '00가0000', certificateId,
                    enteredAt: '2026-12-10T12:00:00+09:00', disinfectionStatus: 'CONFIRMED',
                })),
                pageInfo: { totalElements: 2, totalPages: 1 },
            } : path.endsWith('/personal-information') ? {
                driverName: '합성운전자', driverPhone: '01000000000',
            } : {
                certificateNo: 'TEST-' + path.split('/').at(-1), status: 'VALID',
                maskedDriverName: '합***자', maskedDriverPhone: '010-****-0000',
            },
        }));
        const screen = mount(AdminVehicleVisits, { props: { showSummary: true } });
        await flushPromises();
        const rows = screen.findAll('tbody tr');
        await rows[0].get('td').trigger('click');
        await flushPromises();
        const button = (label) => screen.findAll('button').find((item) => item.text().includes(label));
        const certificate = () => screen.get('[aria-label="소독필증 상세"]').text();
        expect(certificate()).toContain('합***자');
        await button('개인정보 마스킹 해제').trigger('click');
        await flushPromises();
        expect(request).toHaveBeenLastCalledWith('/admin/disinfection-certificates/72/personal-information',
            expect.objectContaining({ signal: expect.any(AbortSignal) }));
        expect(certificate()).toContain('합성운전자');
        await button('개인정보 다시 가리기').trigger('click');
        expect(certificate()).toContain('합***자');
        await button('개인정보 마스킹 해제').trigger('click');
        await flushPromises();
        await rows[1].get('td').trigger('click');
        await flushPromises();
        expect(certificate()).toContain('합***자');
        expect(certificate()).not.toContain('합성운전자');
        screen.unmount();
    });

    // 같은 차량이 여러 번 방문해도 선택한 출입 건의 ID와 역할별 상세 경로를 사용합니다.
    it.each(['admin', 'hub'])('%s 출입 이력에서 선택한 필증을 조회한다', async (role) => {
        const request = vi.spyOn(api, 'get').mockImplementation(async (path) => ({
            code: 'SUCCESS',
            data: path === `/${role}/visits` ? {
                items: [null, 72, 73].map((certificateId, index) => ({
                    entryId: index + 1, plateNumber: '00가0000', certificateId,
                    enteredAt: '2026-12-10T12:00:00+09:00',
                    disinfectionStatus: certificateId === 72 ? 'CONFIRMED' : 'UNCONFIRMED',
                })),
                pageInfo: { totalElements: 3, totalPages: 1 },
            } : {
                certificateNo: 'TEST-' + path.split('/').at(-1),
                plateNumber: '00가0000',
                status: path.endsWith('/72') ? 'EXPIRED' : 'VALID',
            },
        }));
        const screen = mount(AdminVehicleVisits, { props: { showSummary: role === 'admin' } });
        await flushPromises();
        await screen.findAll('tbody tr')[1].get('td').trigger('click');
        await flushPromises();
        expect(request).toHaveBeenLastCalledWith(`/${role}/disinfection-certificates/72`,
            expect.objectContaining({ signal: expect.any(AbortSignal) }));
        expect(screen.get('.vehicle-visits__preview-heading [role="status"]').text()).toBe('만료');
        expect(screen.findAll('tbody tr')[1].get('.vehicle-visits__status').text()).toBe('미확인');
        expect(screen.get('[aria-label="소독필증 상세"]').text()).toContain('TEST-72');
        expect(screen.findAll('button').some((item) => item.text().includes('개인정보 마스킹 해제')))
            .toBe(role === 'admin');
        // 같은 차량이라도 선택한 출입 건의 필증이 유효하면 상태 배지가 바뀝니다.
        await screen.findAll('tbody tr')[2].get('td').trigger('click');
        await flushPromises();
        expect(screen.get('.vehicle-register__detail .vehicle-register__badge').text()).toBe('유효');
        expect(screen.findAll('tbody tr')[2].get('.vehicle-visits__status').text()).toBe('확인');
        expect(screen.get('[aria-label="소독필증 상세"]').text()).toContain('TEST-73');
        screen.unmount();

        const withoutCertificate = mount(AdminVehicleVisits, { props: { showSummary: role === 'admin' } });
        await flushPromises();
        await withoutCertificate.get('tbody tr td').trigger('click');
        expect(withoutCertificate.get('.vehicle-register__detail').text()).toContain('연결된 소독필증이 없습니다.');
        expect(request).toHaveBeenCalledTimes(4);
        withoutCertificate.unmount();
    });

    // 느린 조회에는 중앙 로딩 모달 GIF, 실패에는 재시도가 나타나며 동시에 둘 다 표시되지 않아야 합니다.
    it('공통 조회 상태가 모달 로딩 아이콘과 재시도 동작을 표시한다', async () => {
        const screen = mount(ApiQueryStatus, { props: { pending: true, error: '조회에 실패했습니다.' } });
        expect(screen.get('.loading-modal [role="status"] img').attributes('src')).toContain('session-loading.gif');
        expect(screen.get('picture source').attributes('media')).toBe('(prefers-reduced-motion: reduce)');
        expect(screen.text()).toBe('');

        await screen.setProps({ pending: false });
        expect(screen.find('img').exists()).toBe(false);
        expect(screen.get('[role="alert"]').text()).toBe('조회에 실패했습니다.');
        await screen.get('button').trigger('click');
        expect(screen.emitted('retry')).toHaveLength(1);
        await screen.setProps({ error: '' });
        expect(screen.find('[role="alert"]').exists()).toBe(false);
        screen.unmount();
    });

    // 여러 조회가 동시에 진행돼도 회색 모달 배경은 한 번만 표시하고, 앞 조회가 끝나면 다음 로더로 이어받습니다.
    it('동시 조회 시 로딩 모달을 중복 표시하지 않고 순차 유지한다', async () => {
        const first = mount(ApiQueryStatus, { props: { pending: true, label: '첫 번째 조회' } });
        const second = mount(ApiQueryStatus, { props: { pending: true, error: '이전 오류', label: '두 번째 조회' } });

        expect(first.find('.loading-modal').exists()).toBe(true);
        expect(second.find('.loading-modal').exists()).toBe(false);
        expect(second.find('[role="alert"]').exists()).toBe(false);

        await first.setProps({ pending: false });
        expect(first.find('.loading-modal').exists()).toBe(false);
        expect(second.find('.loading-modal').exists()).toBe(true);

        first.unmount();
        second.unmount();
    });

    // 백그라운드 오류가 이어져도 알림은 하나만 표시하고 다음 성공에서 닫습니다.
    it('인식 기록 수신 장애를 본문 밖에서 한 번 안내하고 복구 시 닫는다', async () => {
        vi.useFakeTimers();
        const close = vi.fn();
        const notice = vi.spyOn(feedback, 'showConnectionWarning').mockReturnValue({ close });
        const poll = vi.fn().mockRejectedValueOnce(new Error()).mockRejectedValueOnce(new Error())
            .mockResolvedValue({ events: [] });
        vi.spyOn(operations, 'getData').mockImplementation((path) => path === '/hub/plate-events'
            ? poll() : Promise.resolve({ items: [], pageInfo: { totalPages: 1 } }));

        const screen = mount(HubPlateRecognitionView, { props: { facility: '합성 시설', facilityId: 1 } });
        await flushPromises();
        await vi.advanceTimersByTimeAsync(5000);
        expect(notice).toHaveBeenCalledExactlyOnceWith('번호판 인식 알림', expect.stringContaining('다시 연결'));
        expect(screen.text()).not.toContain('새 인식 기록을 받지 못했습니다');
        await vi.advanceTimersByTimeAsync(5000);
        expect(poll).toHaveBeenCalledTimes(3);
        expect(close).toHaveBeenCalledTimes(1);
        screen.unmount();
    });

    // 조회된 실시간 번호판이 없으면 인식 결과와 필증의 빈 항목을 모두 —로 표시합니다.
    it('실시간 인식 전에는 번호판과 차량 구분·등록 여부·필증 항목을 —로 표시한다', async () => {
        vi.spyOn(operations, 'getData').mockResolvedValue({ events: [] });
        const screen = mount(HubPlateRecognitionView, { props: { facility: '합성 시설', facilityId: 1 } });
        await flushPromises();
        expect(screen.get('.hub-plate__number').text()).toBe('—');
        expect(screen.findAll('.hub-plate__result-meta dd').map((cell) => cell.text())).toEqual(['—', '—']);
        expect(screen.get('.hub-plate__paper').text()).toContain('차량번호—');
        expect(screen.get('.hub-plate__paper').text()).toContain('차량용도—');
        expect(screen.get('[aria-label="소독지역명"]').attributes()).toHaveProperty('disabled');
        screen.unmount();
    });

    // 버튼 응답은 다음 조회를 기다리지 않고 결과를 채우고, 늦게 온 이전 기록은 그대로 지나갑니다.
    it('버튼으로 읽은 차량번호를 바로 표시하고 늦게 온 이전 기록으로 덮어쓰지 않는다', async () => {
        vi.useFakeTimers();
        const poll = vi.fn().mockResolvedValueOnce({ events: [] }).mockResolvedValueOnce({
            events: [{ recognitionId: 16, plateNumber: '00가0000', recognizedAt: '2026-12-17T09:00:00+09:00' }],
        });
        const load = vi.spyOn(operations, 'getData').mockImplementation(async (path) =>
            path === '/hub/plate-events' ? poll() : { visitId: 17 });
        const screen = mount(HubPlateRecognitionView, { props: { facility: '합성 시설', facilityId: 1 } });
        try {
            await flushPromises();
            screen.getComponent(HubCameraStream).vm.$emit('recognized', {
                recognitionId: 17,
                plateNumber: '99하0000',
                recognizedAt: '2026-12-17T09:00:01+09:00',
                recognitionStatus: 'SUCCESS',
            });
            await flushPromises();
            expect(poll).toHaveBeenCalledTimes(1);
            expect(screen.get('.hub-plate__number').text()).toBe('99하0000');
            expect(load).toHaveBeenCalledWith('/hub/plate-recognitions/17', {}, expect.any(AbortSignal));
            await vi.advanceTimersByTimeAsync(5000);
            expect(poll).toHaveBeenCalledTimes(2);
            expect(screen.get('.hub-plate__number').text()).toBe('99하0000');
        } finally {
            screen.unmount();
        }
    });

    // 등록 차량을 인식하면 소독필증 작성 표에 성명과 연락처도 자동 반영되고, 미등록 번호로 정정하면 이전 값을 비웁니다.
    it('번호판 인식 시 성명과 연락처를 필증에 자동 반영하고 번호 정정 후 다시 반영한다', async () => {
        vi.spyOn(feedback, 'showToast').mockImplementation(() => {});
        const detail = vi.fn()
            .mockResolvedValueOnce({
                visitId: 21,
                hasVisitDraft: false,
                vehicleCategory: 'VT01',
                maskedDriverName: '홍**',
                maskedDriverPhone: '010-****-1234',
            })
            .mockResolvedValueOnce({
                visitId: 21,
                hasVisitDraft: true,
                vehicleCategory: null,
                maskedDriverName: null,
                maskedDriverPhone: null,
            });
        vi.spyOn(operations, 'getData').mockImplementation(async (path) => {
            if (path === '/hub/plate-events') return { events: [] };
            if (path === '/hub/plate-recognitions/21') return detail();
            return {};
        });
        vi.spyOn(operations, 'postData').mockResolvedValue({ plateNumber: '88허9999', registered: false });

        const screen = mount(HubPlateRecognitionView, { props: { facility: '합성 시설', facilityId: 1 } });
        try {
            await flushPromises();
            screen.getComponent(HubCameraStream).vm.$emit('recognized', {
                recognitionId: 21,
                plateNumber: '99하0000',
                vehicleCategory: 'VT01',
                maskedDriverName: '홍**',
                maskedDriverPhone: '010-****-1234',
                registered: true,
                recognizedAt: '2026-12-17T09:00:01+09:00',
                recognitionStatus: 'SUCCESS',
            });
            await flushPromises();
            expect(screen.get('.hub-plate__paper').text()).toContain('성명홍**');
            expect(screen.get('.hub-plate__paper').text()).toContain('연락처010-****-1234');
            expect(screen.get('.hub-plate__paper').text()).toContain('차량번호99하0000');
            expect(screen.get('.hub-plate__paper').text()).toContain('차량용도가축 운반');

            await screen.findAll('button').find((btn) => btn.text() === '차량 번호 정정').trigger('click');
            await screen.get('[aria-label="차량번호 정정 입력"]').setValue('88허9999');
            await screen.get('#plate-correction-form').trigger('submit');
            await flushPromises();
            expect(screen.get('.hub-plate__paper').text()).toContain('성명—');
            expect(screen.get('.hub-plate__paper').text()).toContain('연락처—');
            expect(screen.get('.hub-plate__paper').text()).toContain('차량용도—');
        } finally {
            screen.unmount();
        }
    });

    // 원래 필증 저장 버튼은 응답이 오기 전까지 비활성화하고, 응답이 확인된 뒤에만 토스트를 띄웁니다.
    it('방문 초안 저장 중에는 GIF를 표시하고 중복 저장 없이 결과를 토스트로 안내한다', async () => {
        const toast = vi.spyOn(feedback, 'showToast').mockImplementation(() => {});
        vi.spyOn(operations, 'getData').mockImplementation(async (path) => {
            if (path === '/hub/plate-events') {
                return {
                    events: [{
                        eventId: 12,
                        recognitionId: 12,
                        plateNumber: '합성 차량',
                        recognizedAt: '2026-12-10T12:00:00+09:00',
                        recognitionStatus: 'SUCCESS',
                        registered: true,
                    }],
                    nextCursor: { since: '2026-12-10T12:00:00+09:00', afterEventId: 12 },
                };
            }
            if (path === '/hub/plate-recognitions/12') return { hasVisitDraft: true, visitId: 19 };
            return { items: [], pageInfo: { totalPages: 1 } };
        });
        let finish;
        const patch = vi.spyOn(api, 'patch').mockReturnValue(new Promise((resolve) => { finish = resolve; }));
        const screen = mount(HubPlateRecognitionView, { props: { facility: '합성 시설', facilityId: 1 } });
        await flushPromises();
        await screen.get('#plate-visit-draft').trigger('submit');
        await screen.get('#plate-visit-draft').trigger('submit');
        expect(patch).toHaveBeenCalledTimes(1);
        expect(screen.get('button[form="plate-visit-draft"]').attributes()).toHaveProperty('disabled');
        expect(screen.get('[aria-label="소독필증 작업 처리 중"] img').attributes('src')).toContain('session-loading.gif');
        expect(toast).not.toHaveBeenCalled();
        finish({ data: { registered: true, plateNumber: '합성 차량' } });
        await flushPromises();
        expect(toast).toHaveBeenCalledWith('방문 초안이 저장되었습니다. 등록 차량입니다.', 'success');
        expect(screen.text()).not.toContain('방문 초안이 저장되었습니다');
        screen.unmount();
    });

    // 발급 확인 이후에만 저장/발급하고, 실패하면 진행중을 유지한 채 같은 요청으로 재시도합니다.
    it('작성 중인 인식 건을 발급하고 성공 응답을 받은 뒤 완료를 표시한다', async () => {
        const recognitionEvent = {
            eventId: 12, recognitionId: 12, plateNumber: '합성 차량',
            recognizedAt: '2026-12-10T12:00:00+09:00', recognitionStatus: 'SUCCESS', registered: true,
        };
        vi.spyOn(operations, 'getData').mockImplementation(async (path) => {
            if (path === '/hub/plate-events') return { events: [recognitionEvent] };
            if (path === '/hub/plate-recognitions/12') return { hasVisitDraft: false };
            if (path === '/hub/disinfection-certificates/28') return { certificateNo: 'TEST-28' };
            return { items: [], pageInfo: { totalPages: 1 } };
        });
        const firstIssue = Promise.withResolvers();
        const submit = vi.spyOn(operations, 'postData')
            .mockResolvedValueOnce({ visitId: 19 })
            .mockReturnValueOnce(firstIssue.promise)
            .mockResolvedValueOnce({ certificateId: 28, certificateNo: 'TEST-28' });
        const screen = mount(HubPlateRecognitionView, { props: { facility: '합성 시설', facilityId: 1 } });
        await flushPromises();
        const button = (text) => screen.findAll('button').find((item) => item.text() === text);
        await button('발급').trigger('click');
        expect(submit).not.toHaveBeenCalled();
        await button('완료 확인 및 발급').trigger('click');
        await flushPromises();
        expect(screen.get('.hub-plate__completion--pending').text()).toBe('진행중');
        firstIssue.reject(new Error());
        await flushPromises();
        expect(screen.get('.hub-plate__completion--pending').text()).toBe('진행중');
        expect(submit.mock.calls[0][0]).toBe('/hub/visits');
        expect(submit.mock.calls[1][0]).toBe('/hub/visits/19/disinfection-completion');
        await button('완료 확인 및 발급').trigger('click');
        await flushPromises();
        expect(submit.mock.calls[2]).toEqual(submit.mock.calls[1]);
        expect(screen.get('.hub-plate__paper').text()).toContain('소독완료여부완료');
        expect(screen.get('.hub-plate__paper').text()).toContain('TEST-28');
        expect(button('발급').attributes()).toHaveProperty('disabled');
        screen.unmount();
    });

    // 사진 속 시연 카메라 버튼을 눌러 PNG 요청과 본문 밖의 안내를 함께 검증합니다.
    it('시연 영상 캡처가 파일을 내려받고 토스트만 표시한다', async () => {
        vi.stubEnv('VITE_API_MODE', 'demo');
        const context = { drawImage: vi.fn(), measureText: vi.fn(() => ({ width: 20 })),
            fillRect: vi.fn(), fillText: vi.fn() };
        vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(context);
        vi.spyOn(HTMLCanvasElement.prototype, 'toDataURL').mockReturnValue('data:image/png;base64,AA==');
        const download = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function () {
            expect(this.download).toMatch(/^번호판-시연-.+\.png$/);
        });
        const toast = vi.spyOn(feedback, 'showToast').mockImplementation(() => {});
        const screen = mount(HubPlateRecognitionView, { props: { facility: '합성 시설' } });
        const button = screen.get('[aria-label="시연 이미지 저장"]');
        await button.trigger('click');
        expect(download).not.toHaveBeenCalled();
        expect(toast).toHaveBeenCalledWith(expect.stringContaining('잠시 후'), 'warning');

        Object.defineProperties(screen.get('.hub-plate__camera-frame img').element, {
            naturalWidth: { value: 300 }, naturalHeight: { value: 200 },
        });
        await button.trigger('click');
        expect(context.drawImage).toHaveBeenCalledTimes(1);
        expect(download).toHaveBeenCalledTimes(1);
        expect(toast).toHaveBeenLastCalledWith('시연 화면 이미지를 내려받습니다.', 'info');
        expect(screen.text()).not.toMatch(/시연 화면 이미지를 내려받습니다|시연 화면을 이미지로 저장했습니다/);
        screen.unmount();
    });

    // MJPEG 연결에 실패해도 실제 장비 없이 토스트 안내와 재연결 버튼을 확인합니다.
    it('영상 연결 실패는 토스트로 표시하고 같은 버튼으로 다시 요청할 수 있다', async () => {
        const toast = vi.spyOn(feedback, 'showToast').mockImplementation(() => {});
        vi.spyOn(operations, 'getData').mockResolvedValue({ cameras: [{ cameraId: 7, cameraName: '합성 카메라', streamType: 'MJPEG' }] });
        const connect = vi.spyOn(operations, 'postData').mockRejectedValue(new Error());
        const screen = mount(HubCameraStream);
        await screen.get('button').trigger('click');
        await flushPromises();
        await screen.get('select').setValue('7');
        await screen.get('button').trigger('click');
        await flushPromises();
        expect(connect).toHaveBeenCalledWith('/hub/cameras/7/live-sessions?protocol=MJPEG');
        expect(toast).toHaveBeenCalledExactlyOnceWith(expect.stringContaining('연결하지 못했습니다'), 'error');
        expect(screen.text()).not.toContain('연결하지 못했습니다');
        expect(screen.get('button').attributes()).not.toHaveProperty('disabled');
        screen.unmount();
    });

    // 다음 서버 페이지에 있는 시설도 기존 표에서 선택할 수 있어야 합니다.
    it('시설 마커를 누르면 기존 목록 행을 강조한다', async () => {
        const facility = {
            facilityId: 14, facilityName: '테스트 시설', operationalStatus: 'NORMAL',
            latitude: 36.5, longitude: 126.5, todayCount: 1,
        }
        const loadFacilities = vi.spyOn(operations, 'loadFacilities').mockImplementation(async ({ page }) => ({
            summary: { totalCount: 1, normalCount: 1, normalRate: 100, inspectingCount: 0, stoppedCount: 0 },
            mapMarkers: [facility],
            items: page === 1 ? [facility] : [],
            pageInfo: { totalElements: 1, totalPages: 2 },
        }))
        const screen = mount(AdminFacilityStatus, {
            props: {
                config: { entity: '거점소독시설', showLegend: true }, stats: [], items: [], states: {},
            },
        })
        await flushPromises()
        await screen.get('button[aria-label="지도 테스트 시설"]').trigger('click')
        await flushPromises()

        expect(loadFacilities).toHaveBeenCalledWith(expect.objectContaining({ page: 1 }), expect.any(AbortSignal))
        // 공통 클릭 표는 시설 ID를 행의 data-row-key 속성에 저장합니다.
        expect(screen.get('tr[data-row-key="14"]').classes()).toContain('facility-overview__selected')
        expect(screen.text()).not.toContain('위도')
        expect(screen.find('button[type="submit"]').exists()).toBe(false)
        screen.unmount()
    })

    // 동기화 호출이 실패하면 기존 표를 남기고, 성공하면 같은 유형의 저장 목록을 다시 요청합니다.
    it('통제초소 새로고침 후 공공데이터 목록과 창고 아이콘을 표시한다', async () => {
        const published = {
            facilityId: 42, facilityName: '합성 통제초소', operationalStatus: 'UNKNOWN',
            address: '대구광역시 달성군', operatingHours: '08:00 ~ 20:00', latitude: 35.7, longitude: 128.4,
            todayCount: 0,
        }
        const summary = { totalCount: 1, normalCount: 0, stoppedCount: 0, inspectingCount: 0, todayProcessedCount: 0 }
        const pageInfo = { totalElements: 1, totalPages: 1 }
        const initial = { summary, pageInfo, items: [{ ...published, facilityName: '기존 초소' }], mapMarkers: [] }
        const updated = {
            summary, pageInfo, items: [published], mapMarkers: [published], lastSyncedAt: '2026-12-16T14:00:00+09:00',
        }
        const load = vi.spyOn(operations, 'loadFacilities').mockResolvedValueOnce(initial).mockResolvedValue(updated)
        const sync = vi.spyOn(operations, 'syncFacilities').mockRejectedValueOnce(new Error()).mockResolvedValue({})
        const screen = mount(AdminFacilityStatus, {
            props: { config: { entity: '통제초소', variant: 'facility-overview--checkpoint' },
                stats: [], items: [], states: {} },
        })
        await flushPromises()
        const button = screen.get('button.facility-overview__refresh')
        await button.trigger('click')
        await flushPromises()
        expect(screen.get('[role="alert"]').text()).toContain('공공데이터를 새로 불러오지 못했습니다')
        expect(screen.get('tbody').text()).toContain('기존 초소')
        expect(load).toHaveBeenCalledTimes(1)

        await button.trigger('click')
        await flushPromises()
        expect(sync).toHaveBeenLastCalledWith('CHECKPOINT')
        expect(load).toHaveBeenCalledTimes(2)
        expect(screen.get('tbody').text()).toContain('08:00 ~ 20:00')
        const marker = screen.get('[aria-label="지도 합성 통제초소"]')
        expect(marker.attributes('data-tone')).toBe('checkpoint')
        expect(marker.get('svg.lucide-warehouse').attributes('aria-hidden')).toBe('true')
        expect(screen.text()).toContain('마지막 갱신 2026.12.16 14:00')
        screen.unmount()
    })

    // 가까운 시설을 묶되 확대하면 여러 페이지의 개별 마커와 상태를 다시 표시합니다.
    it.each([
        { view: AdminDisinfectionFacilitiesView, facilityType: 'DISINFECTION_HUB', counts: [4, 1, 1, 2] },
        { view: AdminCheckpointsView, facilityType: 'CHECKPOINT', counts: [4, 1, 2, 6] },
    ])('$facilityType 현황의 목록과 지도, 집계에 예시 운영 상태를 반영한다', async ({ view, facilityType, counts }) => {
        const items = [
            { facilityId: 20, facilityName: '시설 A', address: '합성 주소 A', operationalStatus: 'UNKNOWN' },
            { facilityId: 21, facilityName: '시설 B', address: '합성 주소 B', operationalStatus: 'UNKNOWN' },
            { facilityId: 22, facilityName: '시설 C', address: '합성 주소 C', operationalStatus: 'UNKNOWN' },
            { facilityId: 23, facilityName: '시설 D', address: '합성 주소 D', operationalStatus: 'STOPPED' },
        ].map((item) => ({ ...item, todayCount: 0 }))
        const mapMarkers = items.slice(0, 3).map(({ facilityId }, index) => ({
            facilityId, latitude: 35.7 + index * 0.07, longitude: 128.4,
        }))
        const pageInfo = { totalElements: 4, totalPages: 2 }
        const summary = { totalCount: 4, normalCount: 0, inspectingCount: 0, stoppedCount: 1, todayProcessedCount: 6 }
        const load = vi.spyOn(operations, 'loadFacilities').mockImplementation(async ({ page }) => ({
            summary, pageInfo, mapMarkers, items: items.slice(page * 2, page * 2 + 2),
        }))
        const screen = mount(view)
        await flushPromises()

        const group = screen.get('button[aria-label$="2개소 묶음 확대"]')
        expect(group.get('.kakao-map__marker-count').text()).toBe('2')
        await group.trigger('click')
        expect(screen.find('.kakao-map__marker-count').exists()).toBe(false)
        const labels = ['점검 중', '운영 중단', '정상 운영', '운영 중단']
        expect(screen.findAll('tbody .facility-overview__badge').map((badge) => badge.text())).toEqual(labels)
        const markers = items.slice(0, 3).map((item) => screen.get(`[aria-label="지도 ${item.facilityName}"]`))
        expect(markers.map((marker) => marker.attributes('title')))
            .toEqual(items.slice(0, 3).map((item, index) => `${item.facilityName} · ${labels[index]}`))
        expect(markers.map((marker) => marker.attributes('data-status'))).toEqual(['inspection', 'stopped', 'normal'])
        expect(screen.findAll('[aria-label="지도 운영 상태 범례"] span').map((item) => item.text()))
            .toEqual(['정상 운영', '점검 중', '운영 중단'])
        const cardCounts = () => screen.findAll('.facility-overview__stat strong').map((count) => Number(count.text()))
        expect(cardCounts()).toEqual(counts)
        expect(screen.get('.facility-overview__summary').text()).toContain('25.0%')
        expect(load).toHaveBeenLastCalledWith(expect.objectContaining({ facilityType, page: 1 }), expect.any(AbortSignal))

        await screen.get('input[type="search"]').setValue('주소 a')
        await flushPromises()
        expect(screen.findAll('tbody .facility-overview__badge').map((badge) => badge.text())).toEqual(['점검 중'])
        expect(screen.findAll('.kakao-map__marker')).toHaveLength(1)
        expect(cardCounts()).toEqual(counts)
        expect(load).toHaveBeenCalledTimes(2)
        screen.unmount()
    })

    // 같은 좌표의 두 시설 종류를 숫자 핀 하나로 묶고, 최대 확대에서 원래 아이콘으로 분리합니다.
    it('겹친 거점소독시설과 통제초소를 한 핀으로 표시한다', async () => {
        const markers = ['hub', 'hub', 'checkpoint', 'checkpoint', 'checkpoint'].map((tone, id) => ({
            id, tone, label: `시설 ${id}`, latitude: 36, longitude: 127,
        }))
        const screen = mount(KakaoMap, { props: { label: '방역시설 지도', markers, facilityMarkers: true, interactive: true } })
        await flushPromises()

        const group = screen.get('button[aria-label="방역시설 5개소 묶음 확대"]')
        expect(group.get('.kakao-map__marker-count').text()).toBe('5')
        expect(group.find('.lucide-map-pin').exists()).toBe(true)
        expect(screen.findAll('.kakao-map__marker')).toHaveLength(1)
        expect(group.find('.lucide-house, .lucide-warehouse').exists()).toBe(false)

        const zoom = screen.get('[aria-label="지도 확대"]')
        for (let index = 0; index < 4; index++) await zoom.trigger('click')
        expect(zoom.attributes('disabled')).toBeDefined()
        expect(screen.find('.kakao-map__marker-count').exists()).toBe(false)
        const pins = screen.findAll('button.kakao-map__marker')
        expect(pins).toHaveLength(5)
        expect(screen.findAll('.lucide-house')).toHaveLength(2)
        expect(screen.findAll('.lucide-warehouse')).toHaveLength(3)
        expect(new Set(pins.map((pin) => pin.attributes('data-position'))).size).toBe(1)
        const visibleOffsets = pins.map(({ element }) => [
            element.style.getPropertyValue('--marker-offset-x'), element.style.getPropertyValue('--marker-offset-y'),
        ].join(','))
        expect(new Set(visibleOffsets).size).toBe(5)
        await screen.get('button[aria-label="시설 4"]').trigger('click')
        expect(screen.emitted('select')).toEqual([[4]])
        screen.unmount()
    })

    // 섞인 묶음의 핀 끝은 평균점에 새로 만들지 않고 실제 구성 시설 좌표에 둡니다.
    it('두 종류가 섞인 묶음에서 중심과 가까운 실제 시설 좌표를 사용한다', () => {
        const markers = [
            { id: 1, tone: 'hub', x: 100, y: 100, position: 'hub-one' },
            { id: 2, tone: 'hub', x: 108, y: 100, position: 'hub-two' },
            { id: 3, tone: 'checkpoint', x: 100, y: 100, position: 'checkpoint-one' },
            { id: 4, tone: 'checkpoint', x: 130, y: 130, position: 'checkpoint-two' },
        ]
        const placed = layoutFacilityMarkers(markers, null, true)

        expect(placed).toHaveLength(1)
        expect(placed[0]).toMatchObject({ x: 108, y: 100, position: 'hub-two', count: 4, memberIds: [1, 2, 3, 4] })
    })

    // 지도 상태 체크박스와 목록 검색은 같은 서버 필터를 사용합니다.
    it('GPS 지도에서 상태를 해제하면 목록과 지도 모두에 조회 조건을 적용한다', async () => {
        const getData = vi.spyOn(operations, 'getData').mockResolvedValue({
            kpi: {
                receivingCount: 84_632, noSignalCount: 0, drivingCount: 1, stoppedCount: 0,
                suspectedCount: 0, receivingRate: 100, noSignalRate: 0,
                diffs: { receivingCount: 1982, noSignalCount: 0, drivingCount: 1, stoppedCount: 0, suspectedCount: 0 },
            },
            mapMarkers: [{
                vehicleId: 8, plateNumber: '합성 차량', status: 'DRIVING', latitude: 36.5, longitude: 126.5,
            }],
            items: [],
            pageInfo: { totalElements: 1, totalPages: 1 },
        })
        const screen = mount(AdminGpsMonitoring)
        await flushPromises()
        expect(screen.get('.gps-monitor__delta').text()).toBe('▲ 전일 대비 +1,982대 (+2.4%)')
        expect(screen.get('button[aria-label="지도 차량 합성 차량"]').exists()).toBe(true)
        await screen.get('.gps-map__filters input[value="moving"]').setValue(false)
        await flushPromises()

        expect(getData).toHaveBeenLastCalledWith('/admin/gps/realtime',
            expect.objectContaining({ statuses: 'STOPPED,SUSPECTED,NO_SIGNAL' }), expect.any(AbortSignal))
        expect(screen.find('button[aria-label="지도 차량 합성 차량"]').exists()).toBe(false)
        screen.unmount()
    })

    // 상세 API의 좌표로 주소를 조회하며 이전 차량의 주소 응답이나 조회 실패로 현재 위치를 덮어쓰지 않습니다.
    it('GPS 상세 좌표에서 주소를 조회하고 결과가 없으면 원본 좌표를 표시한다', async () => {
        const callbacks = []
        const coord2Address = vi.fn((longitude, latitude, callback) => callbacks.push(callback))
        window.kakao.maps.services = {
            Geocoder: class { coord2Address = coord2Address },
            Status: { OK: 'OK' },
        }
        const vehicles = [
            { vehicleId: 8, plateNumber: '합성 차량 A', status: 'DRIVING', latitude: 36.5, longitude: 126.5 },
            { vehicleId: 9, plateNumber: '합성 차량 B', status: 'DRIVING', latitude: 36.6, longitude: 126.6 },
        ]
        vi.spyOn(operations, 'getData').mockImplementation(async (path) => {
            if (path === '/admin/gps/realtime') return {
                kpi: { receivingCount: 2, noSignalCount: 0, drivingCount: 2, stoppedCount: 0,
                    suspectedCount: 0, receivingRate: 100, noSignalRate: 0 },
                mapMarkers: vehicles, items: vehicles, pageInfo: { totalElements: 2, totalPages: 1 },
            }
            const vehicleId = Number(path.split('/').at(-1))
            return {
                vehicleId, latitude: 36.7, longitude: vehicleId === 8 ? 126.7 : 126.8,
                currentSpeedKmh: 40, speedTrend: [],
            }
        })
        const screen = mount(AdminGpsMonitoring)
        await flushPromises()
        expect(coord2Address).toHaveBeenLastCalledWith(126.7, 36.7, expect.any(Function))
        expect(screen.get('.gps-detail__location').text()).toContain('36.7, 126.7')

        await screen.get('[aria-label="지도 차량 합성 차량 B"]').trigger('click')
        await flushPromises()
        callbacks[0]([{ road_address: { address_name: '이전 차량 주소' } }], 'OK')
        callbacks[1]([], 'ZERO_RESULT')
        await flushPromises()
        expect(screen.get('.gps-detail__location').text()).toContain('36.7, 126.8')
        expect(screen.get('.gps-detail__location').text()).not.toContain('이전 차량 주소')

        await screen.get('[aria-label="지도 차량 합성 차량 A"]').trigger('click')
        await flushPromises()
        callbacks[2]([{ road_address: { address_name: '합성 도로명 주소' } }], 'OK')
        await flushPromises()
        expect(screen.get('.gps-detail__location').text()).toContain('합성 도로명 주소')
        screen.unmount()
    })

    // 관제 메뉴 안에서만 GPS를 구독하고, 재진입하면 최신 위치를 다시 불러옵니다.
    it('실시간 GPS 관제 메뉴에 있을 때만 위치와 속도를 갱신한다', async () => {
        let stream
        const close = vi.fn()
        const subscribe = vi.spyOn(sse, 'openSseStream').mockImplementation((path, callbacks) => {
            stream = callbacks
            return { close }
        })
        const original = { vehicleId: 8, plateNumber: '합성 차량 A', status: 'DRIVING', latitude: 36.5, longitude: 126.5 }
        const other = { vehicleId: 9, plateNumber: '합성 차량 B', status: 'DRIVING', latitude: 36.4, longitude: 126.4 }
        let records = [original, other]
        let speed = 40
        let failed = false
        const getData = vi.spyOn(operations, 'getData').mockImplementation(async (path) => {
            if (failed) throw new Error('합성 연결 오류')
            if (path === '/admin/gps/realtime') return {
                kpi: { receivingCount: 2, noSignalCount: 0, drivingCount: 2, stoppedCount: 0,
                    suspectedCount: 0, receivingRate: 100, noSignalRate: 0 },
                items: records, mapMarkers: records, pageInfo: { totalPages: 1, totalElements: 2 },
            }
            const vehicleId = Number(path.split('/').at(-1))
            const recordedAt = '2026-12-17T13:30:00+09:00'
            return {
                ...records.find((item) => item.vehicleId === vehicleId), currentSpeedKmh: speed,
                lastReceivedAt: recordedAt, speedTrend: [{ recordedAt, speedKmh: null }, { recordedAt, speedKmh: speed }],
            }
        })
        vi.spyOn(operations, 'loadDashboard').mockResolvedValue({})
        vi.spyOn(operations, 'loadNotifications').mockResolvedValue({ items: [], unreadCount: 0 })
        const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/', component: { template: '<div />' } }] })
        await router.push('/')
        sessionStorage.removeItem(CONSOLE_MENU_KEY)
        const screen = mount(AdminConsole, {
            props: { account: { name: '합성 관리자', role: 'CONTROL_ADMIN' } },
            global: { plugins: [router], stubs: { AdminOverviewView: true }, provide: { 'app-theme': { isDark: false } } },
        })
        const marker = () => screen.get('[aria-label="지도 차량 합성 차량 A"]')
        const detail = () => screen.get('.gps-monitor__detail')
        const selectMenu = (name) => screen.findAll('.ops-sidebar__nav button').find((item) => item.text() === name).trigger('click')
        try {
            await flushPromises()
            expect(subscribe).not.toHaveBeenCalled()

            await selectMenu('실시간 GPS 관제')
            await flushPromises()
            expect(subscribe).toHaveBeenCalledWith('/admin/gps/realtime/stream', expect.any(Object))
            expect(screen.get('.gps-stream-status').text()).toBe('SSE 연결 중')
            expect(detail().text()).toContain('40 km/h')

            failed = true
            stream.onEvent({ event: 'gps-updated', data: '{"vehicleId":8}' })
            await flushPromises()
            expect(marker().exists()).toBe(true)
            expect(detail().text()).toContain('40 km/h')

            failed = false
            speed = 64
            records = [other, { ...original, latitude: 36.6 }]
            const calls = getData.mock.calls.length
            await flushPromises()
            expect(getData).toHaveBeenCalledTimes(calls)
            stream.onError()
            await flushPromises()
            expect(screen.get('.gps-stream-status').text()).toBe('SSE 다시 연결 중')
            stream.onEvent({ event: 'connected', data: 'true' })
            await flushPromises()
            expect(screen.get('.gps-stream-status').text()).toBe('SSE 연결됨')
            expect(JSON.parse(marker().attributes('data-position')).latitude).toBe(36.6)
            expect(detail().text()).toContain('합성 차량 A')
            expect(detail().text()).toContain('64 km/h')
            expect(detail().text()).toContain('36.6, 126.5')
            expect(detail().get('.gps-chart__line').attributes('points').split(' ')).toHaveLength(1)

            stream.onAuthError()
            await flushPromises()
            expect(screen.get('.gps-stream-status').text()).toBe('SSE 인증 필요')

            await selectMenu('종합현황')
            await flushPromises()
            expect(close).toHaveBeenCalledOnce()
            const callsAfterLeaving = getData.mock.calls.length
            stream.onEvent({ event: 'gps-updated', data: '{"vehicleId":8}' })
            await flushPromises()
            expect(getData).toHaveBeenCalledTimes(callsAfterLeaving)

            speed = 68
            await selectMenu('실시간 GPS 관제')
            await flushPromises()
            expect(subscribe).toHaveBeenCalledTimes(2)
            expect(detail().text()).toContain('68 km/h')
        } finally {
            screen.unmount()
            sessionStorage.removeItem(CONSOLE_MENU_KEY)
        }
        expect(close).toHaveBeenCalledTimes(2)
    })

    // 서버 차량을 검색해 선택하고, 반환된 좌표와 시설 마커를 지도와 이벤트에서 확인합니다.
    it('합성 차량의 GPS 좌표와 시설 위치를 카카오맵에 전달한다', async () => {
        vi.useFakeTimers()
        const points = [
            { latitude: 35.774327, longitude: 128.431591 },
            { latitude: 35.696914, longitude: 128.447875 },
        ]
        const loadVehicles = vi.spyOn(operations, 'loadVehicles').mockResolvedValue({
            items: [{ vehicleId: 2402, plateNumber: '가상경로01' }],
            pageInfo: { totalPages: 2, totalElements: 11 },
        })
        const getData = vi.spyOn(operations, 'getData').mockResolvedValue({
            vehicle: { plateNumber: '가상경로01', region: '대구 달성군' },
            summary: {
                totalDistanceKm: 13.28, totalDurationMin: 20,
                visitedFacilityCount: 2, biosecurityStatus: 'FULFILLED',
            },
            coordinates: points,
            events: [{
                ...points[0], seq: 1, occurredAt: '2026-12-16T09:40:00+09:00', eventType: 'OUT',
                facilityName: '모의 거점소독시설', detail: '출발', biosecurityLinked: true,
            }],
        })
        const screen = mount(AdminVehicleTracksView)
        await flushPromises()
        const pagination = screen.get('[aria-label="이동 경로 차량 목록 페이지"]')
        await pagination.get('[aria-label="마지막 페이지"]').trigger('click')
        await flushPromises()
        expect(loadVehicles).toHaveBeenLastCalledWith(
            expect.objectContaining({ page: 1, gpsEquipped: true }), expect.any(AbortSignal),
        )
        await screen.get('[aria-label="차량번호 검색"]').setValue('가상경로01')
        await vi.advanceTimersByTimeAsync(250)
        expect(loadVehicles).toHaveBeenLastCalledWith(
            expect.objectContaining({ page: 0, plateNumber: '가상경로01' }), expect.any(AbortSignal),
        )
        expect(getData).not.toHaveBeenCalled()
        await screen.get('.vehicle-tracks__catalog tbody tr[aria-selected="false"]').trigger('click')
        await flushPromises()

        expect(getData).toHaveBeenCalledWith('/admin/vehicles/2402/gps-tracks',
            expect.any(Object), expect.any(AbortSignal))
        expect(JSON.parse(screen.get('.kakao-map__canvas').attributes('data-path'))).toEqual(points)
        const marker = screen.get('[aria-label="지도 모의 거점소독시설"]')
        await marker.trigger('click')
        expect(marker.attributes('aria-pressed')).toBe('true')
        expect(screen.get('.vehicle-tracks__events tbody tr[aria-selected="true"]').text()).toContain('모의 거점소독시설')
        // 이벤트 행의 시설명 외 다른 셀을 클릭해도 동일하게 행 선택이 토글됩니다.
        await screen.get('.vehicle-tracks__events tbody tr td:last-child').trigger('click')
        expect(marker.attributes('aria-pressed')).toBe('false')
        screen.unmount()
    })

    // 좌표가 없는 시설도 운영 현황에 포함하고, 지도에 표시되는 시설은 같은 상태를 툴팁에 표시합니다.
    it('종합현황에 시설 운영 상태와 GPS 수신 비율, 미이행률을 표시한다', async () => {
        const screen = mount(AdminOverviewView, {
            global: { stubs: { ConsoleChart: true } },
            props: { data: {
                kpi: { registeredVehicleCount: 20, todayEntryCount: 10, todayEntryDiff: 2,
                    todayCertificateCount: 0, todayCertificateDiff: 0, suspectedViolationCount: 1, suspectedViolationDiff: 1 },
                facilityOperationSummary: { totalCount: 5, normalCount: 1, inspectingCount: 0, stoppedCount: 1 },
                facilityMapMarkers: [
                    { facilityId: 20, facilityType: 'DISINFECTION_HUB', operationalStatus: 'UNKNOWN' },
                    { facilityId: 21, facilityType: 'CHECKPOINT', operationalStatus: 'UNKNOWN',
                        facilityName: '합성 통제초소 A', latitude: 35.7, longitude: 128.4 },
                    { facilityId: 22, facilityType: 'DISINFECTION_HUB', operationalStatus: 'UNKNOWN',
                        facilityName: '합성 거점소독시설 A', latitude: 36.1, longitude: 127.3 },
                    { facilityId: 23, facilityType: 'DISINFECTION_HUB', operationalStatus: 'NORMAL' },
                    { facilityId: 24, facilityType: 'CHECKPOINT', operationalStatus: 'STOPPED' },
                ],
                gpsSummary: { receivingCount: 18, noSignalCount: 2 },
                complianceSummary: { totalCount: 10, fulfilledCount: 5, unfulfilledCount: 2, complianceRate: 50 },
                statisticsTrend: [],
                recentEntries: Array.from({ length: 7 }, (_, index) => ({
                    entryId: 7 - index, enteredAt: `2026-12-16T12:${30 - index}:00+09:00`,
                    plateNumber: `합성 차량 ${index + 1}`, facilityType: 'CHECKPOINT',
                    facilityName: '합성 통제초소', judgment: 'FULFILLED',
                })),
            } },
        })
        await flushPromises()

        expect(screen.get('.overview-gps__counts').text()).toContain('대 (90.0%)')
        expect(screen.get('.overview-gps__counts').text()).toContain('대 (10.0%)')
        // 실제 GPS 응답에 시간대별 수치가 없으면 시연 그래프를 표시하지 않습니다.
        expect(screen.get('.overview-gps__empty').text()).toContain('시간대별 GPS 추이 데이터가 없습니다.')
        expect(screen.find('.overview-gps__trend').exists()).toBe(false)
        await screen.setProps({ data: { ...screen.props('data'), gpsTrend: [
            { measuredAt: '2026-12-18T13:00:00+09:00', drivingCount: 2 },
            { measuredAt: '2026-12-18T14:00:00+09:00', drivingCount: 5 },
        ] } })
        await vi.dynamicImportSettled()
        expect(screen.find('.overview-gps__trend').exists()).toBe(true)
        expect(screen.find('.overview-gps__empty').exists()).toBe(false)

        expect(screen.get('.overview-compliance__bar').text()).toContain('미이행 20.0%')
        expect(screen.get('.overview-kpi:has(.overview-kpi__neutral) strong').text()).toBe('2')
        expect(screen.get('.overview-kpis').text()).toContain('전체 3개소 (가동률 66.7%)')
        expect(screen.get('.overview-donut').attributes('aria-label')).toBe('전체 시설 5개소')
        expect(screen.findAll('.overview-legend li').map((row) => row.text())).toEqual([
            '정상 운영2개소 (40.0%)', '점검 중1개소 (20.0%)', '운영 중단2개소 (40.0%)',
        ])
        expect(screen.get('[aria-label="합성 통제초소 A"]').attributes('title')).toBe('합성 통제초소 A · 운영 중단')
        expect(screen.get('[aria-label="합성 거점소독시설 A"]').attributes('title')).toBe('합성 거점소독시설 A · 정상 운영')
        expect(screen.findAll('.kakao-map__marker').map((marker) => marker.attributes('data-status')))
            .toEqual(['normal', 'stopped'])
        expect(screen.get('.overview-middle').element.children).toHaveLength(3)
        expect(screen.get('.overview-bottom').element.children).toHaveLength(2)
        // API에 이력이 더 있어도 미리보기는 최신순 다섯 행만 보여 줍니다.
        expect(screen.findAll('[aria-label="최근 차량 출입 이력"] tbody tr > td:nth-child(2)').map((cell) => cell.text()))
            .toEqual(['합성 차량 1', '합성 차량 2', '합성 차량 3', '합성 차량 4', '합성 차량 5'])
        screen.unmount()
    })

    // 100건 이상 미확인 알림은 99+로 줄이고, 알림 항목을 누르면 해당 화면 이동 이벤트를 보냅니다.
    it('헤더 알림 배지를 99+로 제한하고 알림 클릭으로 이동 이벤트를 전달한다', async () => {
        const alert = { id: 1, text: '방역 미이행 의심 차량 6건 발생', time: '14:26', severity: 'urgent', unread: true };
        const screen = mount(AdminConsoleHeader, {
            props: {
                account: { name: '테스트 관리자', organization: '테스트 기관' },
                roleLabel: '관리자',
                sidebarOpen: false,
                popover: 'alerts',
                serverUnreadCount: 8124,
                alerts: [alert],
            },
        });

        expect(screen.get('.ops-header__profile').text()).toBe('테스트 관리자님');
        expect(screen.get('#console-profile strong').text()).toBe('관리자');
        expect(screen.get('.ops-header__badge').text()).toBe('99+');
        expect(screen.get('.ops-header__badge').attributes('aria-label')).toBe('읽지 않은 알림 8124건');
        await screen.get('.ops-alerts__item').trigger('click');
        expect(screen.emitted('select-alert')).toEqual([[alert]]);
        screen.unmount();
    });

    // 관제 카드의 높이를 유지하기 위해 의심 목록은 서버 페이지로, 최근 이력은 세 건씩 표시합니다.
    it('거점 방역 탐지의 두 목록을 페이지 단위로 조회한다', async () => {
        const records = Array.from({ length: 5 }, (_, index) => ({
            violationId: index + 1, plateNumber: '합성 차량 ' + (index + 1), vehicleType: 'VT01',
            violationType: 'UNVERIFIED', reviewStatus: 'PENDING', detectedAt: '2026-12-15T10:00:00+09:00',
        }))
        const request = vi.spyOn(operations, 'getData').mockImplementation(async (path, params) => {
            if (path === '/hub/biosecurity-violations/summary') {
                return {
                    kpi: { liveEnteringCount: 5, fulfilledCount: 0, suspectedCount: 5, needsCheckCount: 0,
                        fulfilledRate: 0, suspectedRate: 100, needsCheckRate: 0, facilityStatus: 'NORMAL' },
                    facilityDevices: [], dailyTrend: [{ date: '2026-12-15', count: 5 }],
                }
            }
            if (path.startsWith('/biosecurity-violations/')) {
                return {
                    violationId: Number(path.split('/').at(-1)), registered: true, vehicleCategory: '축산관계차량',
                    latestDisinfectionAt: null, certificateStatus: 'NONE', detectedReason: 'UNVERIFIED',
                    entryRecord: null, actions: [],
                }
            }
            if (params.fromDate) return { items: records, pageInfo: { totalElements: 5, totalPages: 1 } }
            return {
                items: records.slice(params.page * params.size, (params.page + 1) * params.size),
                pageInfo: { totalElements: 5, totalPages: 2 },
            }
        })
        const screen = mount(HubDetectionsView, {
            props: { actor: '테스트 담당자' },
            global: { stubs: { ConsoleChart: true } },
        })
        await flushPromises()
        const list = screen.get('[aria-label="미이행 의심 대상 목록"]')
        const recent = screen.get('[aria-label="최근 탐지 기록"]')
        expect(list.findAll('tbody tr')).toHaveLength(3)
        expect(recent.findAll('tbody tr')).toHaveLength(3)
        await screen.get('[aria-label="미이행 의심 대상 목록 페이지"]').findAll('button')
            .find((item) => item.text() === '2').trigger('click')
        await flushPromises()
        expect(request).toHaveBeenCalledWith('/biosecurity-violations', { page: 1, size: 3 }, expect.any(AbortSignal))
        expect(list.findAll('tbody tr')).toHaveLength(2)
        expect(list.text()).toContain('합성 차량 4')
        await screen.get('[aria-label="최근 탐지 기록 페이지"]').findAll('button')
            .find((item) => item.text() === '2').trigger('click')
        expect(recent.findAll('tbody tr')).toHaveLength(2)
        expect(recent.text()).toContain('합성 차량 4')
        expect(screen.text()).toContain('실시간 차량·시설 모니터링')
        expect(screen.text()).toContain('일자별 미이행 탐지 추이')
        screen.unmount()
    })

    // 출입 제한 조치는 확인창에서 최종 승인하기 전까지 서버에 저장 요청을 보내지 않습니다.
    it('거점 방역 미이행 탐지에서 출입 제한 제출 시 확인창을 거친 뒤 저장한다', async () => {
        vi.spyOn(feedback, 'showToast').mockImplementation(() => {});
        vi.spyOn(operations, 'getData').mockImplementation(async (path) => {
            if (path === '/hub/biosecurity-violations/summary') {
                return {
                    kpi: { liveEnteringCount: 1, fulfilledCount: 1, suspectedCount: 1, needsCheckCount: 0,
                        fulfilledRate: 50, suspectedRate: 50, needsCheckRate: 0, facilityStatus: 'NORMAL' },
                    facilityDevices: [],
                    dailyTrend: [{ date: '2026-12-15', count: 1 }],
                };
            }
            if (path === '/biosecurity-violations/9') {
                return {
                    violationId: 9, registered: true, vehicleCategory: '축산관계차량',
                    latestDisinfectionAt: null, certificateStatus: 'NONE', detectedReason: 'UNVERIFIED',
                    entryRecord: null, actions: [],
                };
            }
            return {
                items: [{ violationId: 9, plateNumber: '합성 12가 3456', vehicleType: 'VT01',
                    violationType: 'UNVERIFIED', reviewStatus: 'PENDING', detectedAt: '2026-12-15T10:00:00+09:00' }],
                pageInfo: { totalElements: 1, totalPages: 1 },
            };
        });
        const post = vi.spyOn(operations, 'postData').mockResolvedValue({});
        const screen = mount(HubDetectionsView, {
            props: { actor: '테스트 담당자' },
            global: { stubs: { ConsoleChart: true } },
        });
        await flushPromises();

        await screen.findAll('button').find((btn) => btn.text() === '조치 등록').trigger('click');
        await screen.get('#hub-detection-action select').setValue('출입 제한');
        await screen.get('#hub-detection-action input').setValue('미소독 차량 진입 차단');
        await screen.get('#hub-detection-action').trigger('submit');
        expect(post).not.toHaveBeenCalled();
        expect(screen.get('.ops-confirm-dialog').text()).toContain('출입 제한 조치 확인');

        await screen.findAll('button').find((btn) => btn.text() === '출입 제한 기록').trigger('click');
        await flushPromises();
        expect(post).toHaveBeenCalledWith(
            '/biosecurity-violations/9/actions',
            expect.objectContaining({ actionType: 'RESTRICT_ENTRY' }),
        );
        screen.unmount();
    });

    // 알림·프로필 팝업 내부나 헤더 전환 버튼 클릭은 유지하고, 외부 영역을 클릭할 때만 닫기 이벤트를 보냅니다.
    it('헤더 알림창과 프로필창 외부를 클릭하면 닫기 이벤트를 전달한다', async () => {
        const outside = document.createElement('div');
        document.body.appendChild(outside);
        const screen = mount(AdminConsoleHeader, {
            attachTo: document.body,
            props: {
                account: { name: '테스트 관리자', organization: '테스트 기관' },
                roleLabel: '관리자',
                sidebarOpen: false,
                popover: 'alerts',
                alerts: [],
            },
        });

        await screen.get('#console-alerts strong').trigger('click');
        await screen.get('.ops-header__bell').trigger('click');
        await screen.get('.ops-header__profile').trigger('click');
        expect(screen.emitted('close-popover')).toBeUndefined();

        outside.dispatchEvent(new MouseEvent('click', { bubbles: true }));
        expect(screen.emitted('close-popover')).toHaveLength(1);

        await screen.setProps({ popover: 'profile' });
        await screen.get('#console-profile strong').trigger('click');
        expect(screen.emitted('close-popover')).toHaveLength(1);

        await screen.get('.ops-header__clock').trigger('click');
        expect(screen.emitted('close-popover')).toHaveLength(2);

        screen.unmount();
        outside.remove();
    });

    // CSS 변수 색상을 쓰는 차트에서 호버 시 도형이 사라지지 않도록 기본 emphasis를 비활성화합니다.
    it('공통 차트는 기본 emphasis를 꺼서 CSS 변수 색상을 호버에서도 유지한다', () => {
        const chartStub = { name: 'Echarts', props: ['option'], template: '<div />' };
        const option = {
            series: [
                { type: 'bar', itemStyle: { color: 'var(--status-danger)' }, data: [12] },
                { type: 'line', itemStyle: { color: 'var(--stats-complete)' }, emphasis: { scale: false }, data: [98] },
            ],
        };
        const screen = mount(ConsoleChart, {
            props: { option },
            global: { stubs: { Echarts: chartStub } },
        });

        const passed = screen.getComponent(chartStub).props('option');
        expect(passed.series[0].emphasis).toEqual({ disabled: true });
        expect(passed.series[1].emphasis).toEqual({ scale: false });
        expect(option.series[0].emphasis).toBeUndefined();
        screen.unmount();
    });

    // 주요 알림 창 위에서는 본문 스크롤이 움직이지 않고 알림 목록만 스크롤되도록 휠 이벤트를 제한합니다.
    it('주요 알림 창에서 마우스 휠이 본문으로 전파되지 않고 목록만 스크롤한다', () => {
        const alerts = Array.from({ length: 10 }, (_, index) => ({
            id: index + 1, text: `알림 ${index + 1}`, time: '10:59', severity: 'warning', unread: true,
        }));
        const screen = mount(AdminConsoleHeader, {
            props: {
                account: { name: '테스트 관리자', organization: '테스트 기관' },
                roleLabel: '관리자',
                sidebarOpen: false,
                popover: 'alerts',
                alerts,
            },
        });
        const list = screen.get('.ops-alerts').element;
        Object.defineProperties(list, {
            clientHeight: { value: 200, configurable: true },
            scrollHeight: { value: 400, configurable: true },
        });
        list.scrollTop = 0;

        const titleWheel = new WheelEvent('wheel', { deltaY: 60, bubbles: true, cancelable: true });
        screen.get('#console-alerts strong').element.dispatchEvent(titleWheel);
        expect(titleWheel.defaultPrevented).toBe(true);
        expect(list.scrollTop).toBe(60);

        const middleWheel = new WheelEvent('wheel', { deltaY: 40, bubbles: true, cancelable: true });
        list.dispatchEvent(middleWheel);
        expect(middleWheel.defaultPrevented).toBe(false);

        list.scrollTop = 0;
        const topWheel = new WheelEvent('wheel', { deltaY: -40, bubbles: true, cancelable: true });
        list.dispatchEvent(topWheel);
        expect(topWheel.defaultPrevented).toBe(true);

        list.scrollTop = 200;
        const bottomWheel = new WheelEvent('wheel', { deltaY: 40, bubbles: true, cancelable: true });
        list.dispatchEvent(bottomWheel);
        expect(bottomWheel.defaultPrevented).toBe(true);

        screen.unmount();
    });

    // API 응답 대기 중에도 모달 뒤의 상단 KPI 카드 틀이 비지 않고 유지되는지 확인합니다.
    it('실시간 GPS 관제는 로딩 중에도 상단 KPI 카드 스켈레톤을 표시한다', () => {
        vi.spyOn(operations, 'getData').mockReturnValue(new Promise(() => {}));

        const gps = mount(AdminGpsMonitoring);
        expect(gps.find('.loading-modal').exists()).toBe(true);
        const gpsCards = gps.findAll('.gps-monitor__summary article');
        expect(gpsCards).toHaveLength(5);
        expect(gpsCards[0].text()).toContain('GPS 수신 차량');
        expect(gpsCards[0].text()).toContain('—');
        gps.unmount();
    });

    // 차종과 등록 지역은 결과에서 숨기고 차종 필터는 계속 서버 코드로 조회합니다.
    it('차량 등록 결과에서 차종과 등록 지역을 숨기고 차종 필터로 조회한다', async () => {
        const loadVehicles = vi.spyOn(operations, 'loadVehicles').mockResolvedValue({
            summary: {
                totalCount: 2, activeCount: 2, activeRate: 100,
                gpsEquippedCount: 2, gpsEquippedRate: 100, needsCheckCount: 0, needsCheckRate: 0,
            },
            items: [
                {
                    vehicleId: 1, plateNumber: '가상경로01', vehicleClass: 'TRUCK',
                    vehicleType: 'VT01', region: '대구광역시 달성군', gpsEquipped: true,
                    status: 'ACTIVE', registeredAt: '2026-12-15T00:00:00+09:00',
                },
                {
                    vehicleId: 2, plateNumber: '가상경로02', vehicleClass: 'VAN',
                    vehicleType: 'VT02', region: '대구광역시 군위군', gpsEquipped: true,
                    status: 'ACTIVE', registeredAt: '2026-12-15T00:00:00+09:00',
                },
            ],
            pageInfo: { totalElements: 2, totalPages: 1 },
            availableVehicleClasses: ['OTHER', 'TRAILER', 'TRUCK', 'VAN'],
        });

        const screen = mount(AdminVehicleRegistration);
        await flushPromises();

        const tableText = screen.get('.vehicle-register__table').text();
        expect(tableText).toContain('차량 유형');
        expect(tableText).not.toContain('차종');
        expect(tableText).not.toContain('등록 지역');

        const typeSelect = screen.get('select[aria-label="차종"]');
        const labels = typeSelect.findAll('option').map((option) => option.text());
        expect(labels).toEqual(['전체 차종', '화물차', '승합차', '트레일러', '기타']);

        await typeSelect.setValue('화물차');
        await screen.get('form.vehicle-register__filters').trigger('submit');
        await flushPromises();

        expect(loadVehicles).toHaveBeenLastCalledWith(
            expect.objectContaining({ vehicleClass: 'TRUCK' }),
            expect.anything(),
        );
        screen.unmount();
    });

    // 다른 행으로 선택을 바꿀 때 이전 행의 선택·hover-row 클래스가 남지 않고 단일 행만 유지되는지 확인합니다.
    it('공통 데이터 테이블은 선택 행 전환 시 이전 행 강조와 hover-row 클래스를 즉시 제거한다', async () => {
        const rows = [
            { id: '1', plate: '가상경로03' },
            { id: '2', plate: '가상경로02' },
            { id: '3', plate: '가상경로01' },
        ];
        const wrapper = mount({
            components: { AppDataTable, ElTableColumn },
            props: { current: { type: String, required: true } },
            data: () => ({ rows }),
            template: `
                <AppDataTable :data="rows" row-key="id" :current-row-key="current" clickable>
                    <ElTableColumn prop="plate" label="차량번호" />
                </AppDataTable>
            `,
        }, { props: { current: '1' } });
        await flushPromises();

        const bodyRows = () => wrapper.findAll('.el-table__body tbody tr');
        expect(bodyRows()[0].classes()).toContain('is-selected');
        bodyRows()[0].element.classList.add('hover-row');

        await wrapper.setProps({ current: '2' });
        await flushPromises();

        expect(bodyRows().filter((row) => row.classes().includes('is-selected'))).toHaveLength(1);
        expect(bodyRows()[0].classes()).not.toContain('is-selected');
        expect(bodyRows()[0].classes()).not.toContain('hover-row');
        expect(bodyRows()[1].classes()).toContain('is-selected');
        expect(bodyRows()[1].attributes('aria-selected')).toBe('true');
        expect(bodyRows()[0].attributes('aria-selected')).toBe('false');
        wrapper.unmount();
    });

    // 클릭 가능한 공통 테이블은 어느 셀을 누르거나 행에서 Enter 키를 눌러도 원본 행 인덱스와 함께 row-click을 전달합니다.
    it('공통 데이터 테이블은 행 클릭과 키보드 Enter로 동일하게 선택 이벤트를 전달한다', async () => {
        const rows = [
            { id: '1', name: '청도군거점소독시설', detail: '소독 완료' },
            { id: '2', name: '밀양 거점소독시설', detail: '소독 완료' },
        ];
        const onRowClick = vi.fn();
        const wrapper = mount({
            components: { AppDataTable, ElTableColumn },
            data: () => ({ rows }),
            methods: { onRowClick },
            template: `
                <AppDataTable :data="rows" row-key="id" current-row-key="1" clickable @row-click="onRowClick">
                    <ElTableColumn prop="name" label="시설명" />
                    <ElTableColumn prop="detail" label="상세 정보" />
                    <ElTableColumn label="작업">
                        <template #default><button type="button" class="row-action">작업</button></template>
                    </ElTableColumn>
                </AppDataTable>
            `,
        });
        await flushPromises();

        const bodyRows = wrapper.findAll('.el-table__body tbody tr');
        await bodyRows[1].findAll('td')[1].trigger('click');
        expect(onRowClick).toHaveBeenCalledTimes(1);
        expect(onRowClick.mock.calls[0][0].id).toBe('2');
        expect(onRowClick.mock.calls[0][3]).toBe(1);

        // 행 내부의 전용 버튼 클릭은 행 선택 이벤트를 중복 실행하지 않습니다.
        await bodyRows[1].get('button.row-action').trigger('click');
        expect(onRowClick).toHaveBeenCalledTimes(1);

        await bodyRows[0].trigger('keydown', { key: 'Enter' });
        expect(onRowClick).toHaveBeenCalledTimes(2);
        expect(onRowClick.mock.calls[1][0].id).toBe('1');
        expect(onRowClick.mock.calls[1][3]).toBe(0);
        wrapper.unmount();
    });

    // 시설 목록은 지역 열 대신 주소 열을 표시하고, 운영 상태는 가운데 정렬하며 기존 지역 필터를 유지합니다.
    it('거점소독시설 목록은 주소를 두 번째 열에 표시하고 운영 상태를 가운데 정렬한다', async () => {
        const loadFacilities = vi.spyOn(operations, 'loadFacilities').mockResolvedValue({
            summary: { totalCount: 1, normalCount: 1, inspectingCount: 0, stoppedCount: 0, todayProcessedCount: 0 },
            mapMarkers: [],
            items: [
                {
                    facilityId: 101,
                    facilityName: '합성 거점소독소',
                    region: '전북특별자치도 정읍시',
                    address: '전북특별자치도 정읍시 합성면 123-45',
                    operationalStatus: 'NORMAL',
                    operatingHours: '00:00 - 24:00',
                    publicContactPhone: '063-000-0000',
                    todayCount: 0,
                    lastInspectedDate: null,
                },
            ],
            pageInfo: { totalElements: 1, totalPages: 1 },
        });

        const screen = mount(AdminDisinfectionFacilitiesView);
        await flushPromises();

        const headers = screen.findAll('.facility-overview__table thead th');
        expect(headers.map((header) => header.text())).toEqual([
            '시설명', '주소', '운영 상태', '금일 소독 건수', '최근 점검일',
        ]);
        expect(headers[2].classes()).toContain('is-center');

        const cells = screen.findAll('.facility-overview__table tbody tr')[0].findAll('td');
        expect(cells[0].text()).toBe('합성 거점소독소');
        expect(cells[1].text()).toBe('전북특별자치도 정읍시 합성면 123-45');
        expect(cells[2].classes()).toContain('is-center');

        const regionSelect = screen.get('select[aria-label="시설 지역"]');
        expect(regionSelect.find('option').text()).toBe('전체 지역');
        await regionSelect.setValue('전북특별자치도');
        await flushPromises();

        expect(loadFacilities).toHaveBeenLastCalledWith(
            expect.objectContaining({
                facilityType: 'DISINFECTION_HUB',
                region: expect.stringContaining('전북'),
            }),
            expect.any(AbortSignal),
        );
        screen.unmount();
    });
})
