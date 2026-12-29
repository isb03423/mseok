import { stubKakaoMaps } from './kakaoMapsStub.js'
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import * as operations from '../api/operations.js'
import { CONSOLE_MENU_KEY, HUB_MENUS } from '../api/consoleMenus.js'
import { api } from '../api/client.js';
import * as feedback from '../utils/feedback.js';
import AdminConsoleSidebar from '../components/AdminConsoleSidebar.vue';
import * as hubPlateDemo from '../api/hubPlateDemo.js';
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
import AdminOverviewView from '../views/AdminOverviewView.vue'
import AdminViolationsView from '../views/AdminViolationsView.vue'
import AdminVehicleTracksView from '../views/AdminVehicleTracksView.vue'
import HubDetectionsView from '../views/HubDetectionsView.vue';
import HubPlateRecognitionView from '../views/HubPlateRecognitionView.vue';
import { layoutFacilityMarkers } from '../utils/facilityMarkerLayout.js'

beforeEach(() => {
    vi.stubEnv('VITE_API_MODE', 'api')
    stubKakaoMaps()
    vi.spyOn(operations, 'loadCertificateDestinations').mockResolvedValue([
        { facilityId: 101, facilityName: '합성 농가' },
        { facilityId: 102, facilityName: '합성 목적지' },
        { facilityId: 103, facilityName: '이전 도착지', address: '충청남도 홍성군 합성로 12' },
    ])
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
            kpi: { todayEntries: 15, entriesDiff: 2, todayCertificates: 10, certificatesDiff: 1,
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
        const unexpectedRequest = vi.spyOn(operations, 'getData')
        const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/', component: { template: '<div />' } }] })
        await router.push('/')
        sessionStorage.setItem(CONSOLE_MENU_KEY, '방역 미이행 탐지')
        const screen = mount(AdminConsole, {
            props: { account: { name: '합성 거점 관리자', role: 'HUB_ADMIN' } },
            global: { plugins: [router], stubs: { ConsoleChart: true }, provide: { 'app-theme': { isDark: false } } },
        })
        await flushPromises()
        await vi.dynamicImportSettled()
        const overview = screen.get('.hub-overview')
        expect(sessionStorage.getItem(CONSOLE_MENU_KEY)).toBeNull()
        expect(screen.find('.hub-detections').exists()).toBe(false)
        expect(overview.get('.hub-overview__kpis').text()).toContain('15대')
        expect(overview.get('.hub-overview__kpis').text()).toContain('90.0%')
        expect(overview.find('[aria-label="최근 방역 미이행 의심 차량 상세보기"]').exists()).toBe(false)
        const disabled = HUB_MENUS.find((item) => item.label === '방역 미이행 탐지')
        expect(disabled.disabled).toBe(true)
        // 보존된 실제 메뉴 객체와 기존 URL을 직접 전달해도 활성화되지 않습니다.
        screen.getComponent(AdminConsoleSidebar).vm.$emit('select-page', disabled)
        await router.push('/?menu=방역%20미이행%20탐지')
        await flushPromises()
        expect(screen.get('h1').text()).toBe('종합현황')
        expect(screen.find('.hub-detections').exists()).toBe(false)
        expect(unexpectedRequest.mock.calls.some(([path]) => /biosecurity-violations/.test(path))).toBe(false)
        expect(overview.findAll('.hub-overview__grid > .overview-card')).toHaveLength(4)
        expect(overview.get('.hub-hourly').attributes('aria-label')).toContain('08시 12대')
        expect(overview.get('.hub-hourly').attributes('aria-label')).toContain('23시 0대')
        const rows = overview.findAll('[aria-label="최근 차량 소독 이력"] tbody tr')
        expect(rows[0].text()).toContain('발급 완료')
        expect(rows[0].get('[title="TEST-CERTIFICATE-20261218-00001"]').exists()).toBe(true)
        expect(rows[1].get('.hub-tone--failed').text()).toBe('미발급')
        // API 응답에 탐지 기록이 있어도 해당 카드에는 내용을 그리지 않습니다.
        expect(overview.find('[aria-label="최근 방역 미이행 의심 차량"]').exists()).toBe(false)
        expect(overview.get('.hub-overview__placeholder').text()).toBe('')
        expect(overview.get('[aria-label="최근 차량 소독 이력"]').text()).toContain('소독 일시')
        screen.unmount()
    })

    // 통합관리자의 탐지 화면은 API 목록·집계와 최종 번호를 사용하고 선택한 차량의 발생일을 경로 화면에 전달합니다.
    it('농가 탐지 결과를 검색하고 연결 차량의 KST 발생일로 경로를 조회한다', async () => {
        const detectedAt = '2026-12-18T00:10:00+09:00';
        const request = vi.spyOn(operations, 'getData').mockImplementation(async (path) => {
            if (path === '/biosecurity-violations') return { items: [{ violationId: 7, plateNumber: '00가0002',
                violationType: 'NO_RECORD', reviewStatus: 'PENDING', detectedAt }], pageInfo: { totalElements: 9, totalPages: 2 } };
            if (path === '/admin/biosecurity-violations/summary') return { kpi: { todayDetectedCount: 9,
                needsCheckCount: 9, inProgressCount: 0, completedCount: 0 }, byType: [{ label: '소독 이력 없음', count: 9 }] };
            if (path === '/biosecurity-violations/7') return { vehicleId: 17, plateNumber: '00가0002',
                entryRecord: { facilityName: '합성 농가' } };
            if (path === '/admin/vehicles/17/gps-tracks') return { coordinates: [], events: [], summary: {} };
            throw new Error('Unexpected path ' + path);
        });
        vi.spyOn(operations, 'loadRouteVehicles').mockResolvedValue({ items: [], pageInfo: { totalElements: 0, totalPages: 0 } });
        const screen = mount(AdminViolationsView, { global: { stubs: { ConsoleChart: true } } });
        await flushPromises();
        expect(screen.get('#violation-results-title').text()).toContain('전체 9건');
        expect(screen.get('.violation-detail').text()).toContain('합성 농가');
        // 실제 API의 탐지 시각도 KST 날짜와 분까지 표시하고 상세에는 위험 유형을 강조합니다.
        expect(screen.get('tbody time').text()).toBe('2026.12.18 00:10');
        expect(screen.get('.violation-detail__danger').text()).toBe('소독 이력 없음');
        expect(screen.get('.violation-detail').findAll('dt').map((label) => label.text()))
            .toEqual(['차량번호', '탐지 유형', '시설명']);
        await screen.get('[aria-label="탐지 차량번호 검색"]').setValue('00가0002');
        await screen.get('form').trigger('submit');
        await flushPromises();
        expect(request).toHaveBeenCalledWith('/biosecurity-violations', { page: 0, size: 7, plateNumber: '00가0002' }, expect.any(AbortSignal));
        await screen.findAll('button').find((item) => item.text() === '차량 이동 경로 조회').trigger('click');
        const [target] = screen.emitted('open-track')[0];
        expect(target).toEqual({ id: 17, plate: '00가0002', date: '2026-12-18' });
        screen.unmount();
        const tracks = mount(AdminVehicleTracksView, { props: { initialTarget: target } });
        await flushPromises();
        expect(operations.loadRouteVehicles).toHaveBeenCalledWith(expect.objectContaining({
            plateNumber: target.plate, from: '2026-12-18T00:00:00+09:00', to: '2026-12-18T23:59:59.999999+09:00',
        }), expect.any(AbortSignal));
        expect(request).toHaveBeenCalledWith('/admin/vehicles/17/gps-tracks', expect.objectContaining({
            from: '2026-12-18T00:00:00+09:00', to: '2026-12-18T23:59:59.999999+09:00',
        }), expect.any(AbortSignal));
        expect(tracks.get('.vehicle-tracks__map-card').text()).toContain('조회 조건에 맞는 이동 경로가 없습니다.');
        tracks.unmount();
    });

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

    // 서버가 확정한 번호와 전체 건수는 그대로 표시하고 미등록·저신뢰도 인식도 목록에 유지합니다.
    it.each([true, false])('출입 조회는 최종 번호와 서버의 페이지 정보를 사용한다 (통합=%s)', async (showSummary) => {
        const item = { entryId: 1, plateNumber: '00가0002', recognizedPlate: '00가0001',
            correctedPlate: '00가0002', registered: false, recognitionStatus: 'LOW_CONFIDENCE',
            enteredAt: '2026-12-10T12:00:00+09:00', facilityName: '합성 시설', disinfectionStatus: 'UNCONFIRMED' };
        const request = vi.spyOn(api, 'get').mockResolvedValue({ code: 'SUCCESS', data: {
            items: [item], pageInfo: { totalElements: 11, totalPages: 2 },
            summary: { todayCount: 11, confirmedCount: 3, unconfirmedCount: 8, cumulativeCount: 21 },
        } });
        const screen = mount(AdminVehicleVisits, { props: { showSummary } });
        try {
            await flushPromises();
            expect(screen.get('tbody').text()).toContain('00가0002');
            expect(screen.get('tbody').text()).not.toContain('00가0001');
            expect(screen.get('#vehicle-visits-title').text()).toContain('총 11건');
            await screen.get('input[placeholder^="차량번호를 입력하세요."]').setValue('00가0002');
            await screen.get('form').trigger('submit');
            await flushPromises();
            expect(request).toHaveBeenLastCalledWith(showSummary ? '/admin/visits' : '/hub/visits', {
                params: expect.objectContaining({ plateNumber: '00가0002', page: 0, size: 10 }),
                signal: expect.any(AbortSignal),
            });
        } finally {
            screen.unmount();
        }
    });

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
        // 목록이 있으면 첫 행이 자동 선택되어 미리보기가 열리고 닫기 X 버튼은 표시하지 않습니다.
        const button = (label) => screen.get(`button[aria-label="${label}"]`);
        expect(button('개인정보 마스킹 해제').text()).toBe('');
        expect(screen.find('button[aria-label="소독필증 미리보기 닫기"]').exists()).toBe(false);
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
                    facilityType: role === 'hub' ? 'DISINFECTION_HUB' : 'CHECKPOINT',
                    enteredAt: '2026-12-10T12:00:00+09:00',
                    disinfectionStatus: certificateId === 72 ? 'CONFIRMED' : 'UNCONFIRMED',
                })),
                pageInfo: { totalElements: 3, totalPages: 1 },
            } : {
                certificateNo: 'TEST-' + path.split('/').at(-1),
                plateNumber: '00가0000',
                status: path.endsWith('/72') ? 'EXPIRED' : 'VALID',
                region: '시설 소재지',
                disinfectionZoneType: path.endsWith('/72') ? '발생지, 기타' : null,
                regionName: path.endsWith('/72') ? '합성 소독지역' : null,
            },
        }));
        const screen = mount(AdminVehicleVisits, { props: { showSummary: role === 'admin' } });
        await flushPromises();
        await screen.findAll('tbody tr')[1].get('td').trigger('click');
        await flushPromises();
        expect(request).toHaveBeenLastCalledWith(`/${role}/disinfection-certificates/72`,
            expect.objectContaining({ signal: expect.any(AbortSignal) }));
        const badge = () => screen.find('.vehicle-visits__preview-heading [role="status"]');
        const notice = () => screen.get('.disinfection-certificate__notice');
        expect(badge().exists()).toBe(false);
        // 거점에서 이번에 발급한 필증은 만료 후에도 당시 소독 완료 기록으로 남습니다.
        const hub = role === 'hub';
        expect(notice().text()).toBe(hub ? '위 차량의 소독 완료 기록을 확인했습니다.' : '위 차량의 소독 상태를 확인이 필요합니다.');
        expect(notice().classes().includes('disinfection-certificate__notice--unconfirmed')).toBe(!hub);
        expect(screen.findAll('tbody tr')[1].get('.vehicle-visits__status').text()).toBe(hub ? '확인' : '미확인');
        expect(screen.get('[aria-label="소독필증 상세"]').text()).toContain('TEST-72');
        expect(screen.get('[aria-label="소독필증 상세"]').text()).toContain('소독지역발생지, 기타(합성 소독지역)');
        expect(screen.find('button[aria-label="개인정보 마스킹 해제"]').exists()).toBe(role === 'admin');
        // 이전 방문의 유효 필증을 미리 봐도 이번 거점 방문 상태는 미확인으로 유지됩니다.
        await screen.findAll('tbody tr')[2].get('td').trigger('click');
        await flushPromises();
        expect(badge().exists()).toBe(false);
        expect(notice().text()).toBe(hub ? '이번 방문의 소독 완료 기록이 없습니다.' : '위 차량의 소독 완료 기록을 확인했습니다.');
        expect(notice().classes().includes('disinfection-certificate__notice--unconfirmed')).toBe(hub);
        expect(screen.findAll('tbody tr')[2].get('.vehicle-visits__status').text()).toBe(hub ? '미확인' : '확인');
        expect(screen.get('[aria-label="소독필증 상세"]').text()).toContain('TEST-73');
        expect(screen.get('[aria-label="소독필증 상세"]').text()).toContain('소독지역—');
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

    it('번호판 SSE 이벤트 수신 즉시 기존 조회 API로 자동 저장 결과를 화면에 표시한다', async () => {
        vi.useFakeTimers();
        let streamOptions;
        const close = vi.fn();
        vi.spyOn(operations, 'subscribePlateEvents').mockImplementation((facilityId, options) => {
            expect(facilityId).toBe(1);
            streamOptions = options;
            return { close };
        });
        const event = { eventId: 17, plateNumber: '00가0000', recognitionStatus: 'SUCCESS',
            recognizedAt: new Date().toISOString(), registered: false };
        const poll = vi.fn().mockResolvedValue({ events: [] });
        vi.spyOn(operations, 'getData').mockImplementation(async (path) =>
            path === '/hub/plate-events' ? poll() : { plateNumber: event.plateNumber, registered: false });
        const screen = mount(HubPlateRecognitionView, { props: { facility: '합성 시설', facilityId: 1 } });
        try {
            await flushPromises();
            streamOptions.onOpen();
            await flushPromises();
            const count = poll.mock.calls.length;
            await vi.advanceTimersByTimeAsync(10000);
            expect(poll).toHaveBeenCalledTimes(count);
            poll.mockResolvedValueOnce({ events: [event] });
            streamOptions.onEvent({ event: 'plate-event', data: JSON.stringify({ eventId: 17, automatic: true, hasPlate: true }) });
            await flushPromises();
            expect(poll).toHaveBeenCalledTimes(count + 1);
            expect(screen.get('.hub-plate__number').text()).toBe('00가0000');
        } finally {
            screen.unmount();
            expect(close).toHaveBeenCalledOnce();
        }
    });

    it.each([['SSE', 'FAIL'], ['주기적 조회', 'LOW_CONFIDENCE'], ['인식 API', 'FAIL']])(
        '%s에서 번호판이 없는 %s 결과를 받으면 이전 차량을 지우고 번호를 정정할 수 있다', async (transport, result) => {
        vi.useFakeTimers();
        let streamOptions;
        vi.spyOn(operations, 'subscribePlateEvents').mockImplementation((_, options) => {
            streamOptions = options;
            return { close: vi.fn() };
        });
        const success = { eventId: 17, plateNumber: '00가0000', recognitionStatus: 'SUCCESS',
            recognizedAt: '2026-12-21T09:00:00+09:00', registered: true, vehicleCategory: 'VT01' };
        const failure = { eventId: 18, plateNumber: null, recognitionStatus: result,
            recognizedAt: '2026-12-21T09:00:01+09:00', registered: false, visitId: 18 };
        let events = [success];
        let detail = { ...failure, result, entryResult: 'WAITING', hasVisitDraft: false };
        const toast = vi.spyOn(feedback, 'showToast').mockImplementation(() => {});
        const query = vi.spyOn(operations, 'getData').mockImplementation(async (path) => {
            if (path === '/hub/plate-events') return { events };
            if (path === '/hub/plate-recognitions/17') return { ...success, maskedDriverName: '합성 운전자' };
            return detail;
        });
        const save = vi.spyOn(operations, 'postData').mockImplementation(async () => {
            detail = { ...detail, plateNumber: '00가 0004', correctedPlate: '00가 0004', hasVisitDraft: true };
            return detail;
        });
        const screen = mount(HubPlateRecognitionView, { props: { facility: '합성 시설', facilityId: 1 } });
        try {
            await flushPromises();
            if (transport !== '주기적 조회') {
                streamOptions.onOpen();
                await flushPromises();
            }
            expect(screen.get('.hub-plate__number').text()).toBe(success.plateNumber);
            expect(screen.get('.hub-plate__paper').text()).toContain('합성 운전자');

            events = [failure];
            const signal = () => streamOptions.onEvent({ event: 'plate-event', data: JSON.stringify({
                eventId: failure.eventId, recognizedAt: failure.recognizedAt, automatic: true, hasPlate: false,
            }) });
            if (transport === '인식 API') screen.getComponent(HubCameraStream).vm.$emit('recognized', failure);
            else if (transport === 'SSE') signal();
            else await vi.advanceTimersByTimeAsync(5000);
            await flushPromises();

            expect(screen.get('.hub-plate__number').text()).toBe('—');
            expect(screen.findAll('.hub-plate__result-meta dd').map((cell) => cell.text())).toEqual(['—', '—']);
            expect(screen.get('.hub-plate__paper').text()).not.toContain('합성 운전자');
            expect(screen.get('.hub-plate__paper').text()).toContain('차량번호—');
            expect(screen.get('.hub-plate__issue').attributes()).toHaveProperty('disabled');
            expect(query).toHaveBeenCalledWith('/hub/plate-recognitions/18', {}, expect.any(AbortSignal));
            const correction = screen.findAll('button').find((button) => button.text() === '차량번호 정정');
            expect(correction.element.disabled).toBe(false);
            expect(toast).toHaveBeenCalledExactlyOnceWith(
                '번호판 글자를 읽지 못했습니다. 위치를 조정해 다시 시도하거나 직접 입력해 주세요.',
                'warning', { dedupeWithEvent: false });

            if (transport !== '주기적 조회') signal();
            else await vi.advanceTimersByTimeAsync(5000);
            await flushPromises();
            expect(toast).toHaveBeenCalledTimes(1);
            await correction.trigger('click');
            expect(screen.get('[aria-label="차량번호 정정 입력"]').element.value).toBe('');
            await screen.get('[aria-label="차량번호 정정 입력"]').setValue('00가0004');
            await screen.get('#plate-correction-form').trigger('submit');
            await flushPromises();
            expect(save).toHaveBeenCalledWith('/hub/visits', expect.objectContaining({
                recognitionId: failure.eventId, plateNumber: '00가0004',
            }));
            expect(screen.get('.hub-plate__number').text()).toBe('00가 0004');
            expect(screen.find('.hub-plate__admission form').exists()).toBe(true);
        } finally {
            screen.unmount();
        }
    });

    // 조회된 실시간 번호판이 없으면 인식 결과와 필증의 빈 항목을 모두 —로 표시합니다.
    it('실시간 인식 전에는 번호판과 차량 구분·등록 여부·필증 항목을 —로 표시한다', async () => {
        vi.spyOn(operations, 'getData').mockResolvedValue({ events: [] });
        const screen = mount(HubPlateRecognitionView, { props: { facility: '합성 시설', facilityId: 1 } });
        await flushPromises();
        expect(screen.get('.hub-plate__number').text()).toBe('—');
        expect(screen.findAll('.hub-plate__result-meta dd').map((cell) => cell.text())).toEqual(['—', '—']);
        expect(screen.get('.hub-plate__paper').text()).toContain('차량번호—');
        expect(screen.get('.hub-plate__paper').text()).toContain('차량 용도—');
        expect(screen.get('[aria-label="기타 소독지역"]').attributes()).toHaveProperty('disabled');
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
                plateNumber: '99하0000', recognizedPlate: '99하0001', correctedPlate: '99하0000', registered: true,
                hasVisitDraft: false,
                vehicleCategory: 'VT01',
                maskedDriverName: '홍**',
                maskedDriverPhone: '010-****-1234',
            })
            .mockResolvedValueOnce({
                visitId: 21,
                plateNumber: '88허 9999', recognizedPlate: '99하0001', correctedPlate: '88허 9999', registered: false,
                hasVisitDraft: true, entryResult: 'WAITING',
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
                plateNumber: '99하0001',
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
            expect(screen.get('.hub-plate__paper').text()).toContain('차량 용도가축 운반');

            await screen.findAll('button').find((btn) => btn.text() === '차량번호 정정').trigger('click');
            await screen.get('[aria-label="차량번호 정정 입력"]').setValue('88허9999');
            await screen.get('#plate-correction-form').trigger('submit');
            await flushPromises();
            // 미등록 차량의 수동 입력란은 이전 번호의 값을 사용하지 않고 승인 전까지 잠급니다.
            for (const label of ['성명', '연락처']) {
                expect(screen.get(`[aria-label="${label}"]`).element.value).toBe('');
                expect(screen.get(`[aria-label="${label}"]`).attributes()).toHaveProperty('disabled');
            }
            expect(screen.find('[aria-label="차량 용도"]').exists()).toBe(false);
            expect(screen.get('.hub-plate__paper').text()).toContain('차량 용도—');
            expect(screen.get('.hub-plate__number').text()).toBe('88허 9999');
            expect(screen.get('.hub-plate__paper').text()).toContain('차량번호88허 9999');
            expect(screen.get('.hub-plate__result-meta').text()).toContain('미등록');
            expect(screen.get('.hub-plate__issue').attributes()).toHaveProperty('disabled');
            expect(screen.get('.hub-plate__admission').text()).toContain('판정 대기');
            expect(screen.get('.hub-plate__admission form').exists()).toBe(true);
        } finally {
            screen.unmount();
        }
    });

    // 수동 버튼 인식 실패는 다음 이벤트 조회를 기다리지 않고 차량번호를 직접 입력할 수 있습니다.
    it('실시간 인식 실패 후 수동 번호를 입력하고 상세의 최종 번호를 표시한다', async () => {
        const detail = vi.fn().mockResolvedValueOnce({ plateNumber: null, registered: false, hasVisitDraft: false })
            .mockResolvedValueOnce({ plateNumber: '00가 0004', correctedPlate: '00가 0004', registered: false,
                hasVisitDraft: true, visitId: 24, entryResult: 'WAITING', result: 'FAIL' });
        vi.spyOn(operations, 'getData').mockImplementation(async (path) => {
            if (path === '/hub/plate-events') return { events: [] };
            if (path === '/hub/camera-streams') return { cameras: [] };
            return detail();
        });
        const save = vi.spyOn(operations, 'postData').mockResolvedValue({ plateNumber: '00가 0004', registered: false });
        const screen = mount(HubPlateRecognitionView, { props: { facility: '합성 시설', facilityId: 1 } });
        try {
            await flushPromises();
            screen.getComponent(HubCameraStream).vm.$emit('recognized', { recognitionId: 24, plateNumber: null,
                recognitionStatus: 'FAIL', recognizedAt: '2026-12-17T09:00:01+09:00' });
            await flushPromises();
            expect(screen.get('.hub-plate__number').text()).toBe('—');
            await screen.findAll('button').find((btn) => btn.text() === '차량번호 정정').trigger('click');
            await screen.get('[aria-label="차량번호 정정 입력"]').setValue('00가0004');
            await screen.get('#plate-correction-form').trigger('submit');
            await flushPromises();
            expect(save).toHaveBeenCalledWith('/hub/visits', expect.objectContaining({ recognitionId: 24, plateNumber: '00가0004' }));
            expect(screen.get('.hub-plate__number').text()).toBe('00가 0004');
            expect(screen.get('.hub-plate__result-meta').text()).toContain('미등록');
            expect(screen.get('.hub-plate__issue').attributes()).toHaveProperty('disabled');
            expect(screen.get('.hub-plate__admission').text()).toContain('판정 대기');
            expect(screen.get('.hub-plate__admission form').exists()).toBe(true);
        } finally {
            screen.unmount();
        }
    });

    it('미등록 방문을 실제 판정 API로 승인하고 성공한 뒤 소독필증을 발급한다', async () => {
        const toast = vi.spyOn(feedback, 'showToast').mockImplementation(() => {});
        const event = { recognitionId: 31, plateNumber: '00가0005', registered: false,
            recognizedAt: '2026-12-21T09:00:00+09:00', recognitionStatus: 'SUCCESS' };
        let detail = { ...event, visitId: 73, hasVisitDraft: false, entryResult: 'WAITING', result: 'SUCCESS' };
        vi.spyOn(operations, 'subscribePlateEvents').mockReturnValue({ close: vi.fn() });
        vi.spyOn(operations, 'getData').mockImplementation(async (path) => {
            if (path === '/hub/plate-events') return { events: [event] };
            if (path === '/hub/plate-recognitions/31') return detail;
            return {
                certificateNo: 'TEST-73', maskedDriverName: '합**', maskedDriverPhone: '010-****-5678',
                vehicleType: null, routeFrom: '합성 시설', routeTo: '합성 농가',
            };
        });
        const pending = Promise.withResolvers();
        const patch = vi.spyOn(api, 'patch').mockReturnValueOnce(pending.promise).mockImplementation(async (path, body) => {
            detail = { ...detail, manualDecision: body.decision, manualDecisionReason: body.reason };
            return { data: { entryId: 73, manualDecision: 'APPROVED',
                reason: body.reason, gateCommand: 'OPEN', entryResult: 'WAITING' } };
        });
        const post = vi.spyOn(operations, 'postData').mockImplementation(async (path) => {
            if (path === '/hub/visits') {
                detail = { ...detail, hasVisitDraft: true };
                return { visitId: 73, plateNumber: event.plateNumber, registered: false };
            }
            return { certificateId: 73, certificateNo: 'TEST-73' };
        });
        const screen = mount(HubPlateRecognitionView, {
            props: { facility: '합성 시설', facilityId: 1 }, attachTo: document.body,
        });
        try {
            await flushPromises();
            const button = (text) => screen.findAll('button').find((item) => item.text() === text);
            const request = { decision: 'APPROVED', reason: '합성 사유' };
            const admission = screen.get('.hub-plate__admission');
            const confirm = () => screen.get('.app-confirm-dialog__button--primary');
            expect(button('발급').attributes()).toHaveProperty('disabled');
            // 실제 API 모드도 시연과 같은 입력란과 버튼을 사용합니다.
            expect(admission.findAll('label').map((label) => label.text())).toEqual(['출입 사유 *']);
            expect(admission.findAll('button').map((item) => item.text())).toEqual(['승인', '거부']);
            await admission.get('[aria-label="출입 사유"]').setValue(request.reason);
            await screen.get('.hub-plate__admission form').trigger('submit');
            expect(patch).not.toHaveBeenCalled();
            await confirm().trigger('click');
            await confirm().trigger('click');
            expect(patch).toHaveBeenCalledExactlyOnceWith('/hub/visits/73/entry-decision', request);
            expect(button('발급').attributes()).toHaveProperty('disabled');
            pending.reject(new Error('Synthetic connection failure'));
            await flushPromises();
            expect(screen.get('.ops-confirm-dialog').text()).toContain('출입 판정을 저장하지 못했습니다.');
            await confirm().trigger('click');
            await flushPromises();
            expect(patch).toHaveBeenNthCalledWith(2, '/hub/visits/73/entry-decision', request);
            expect(screen.get('.hub-plate__admission [role="status"]').text()).toBe('출입 승인');
            expect(button('차량번호 정정').attributes()).toHaveProperty('disabled');
            expect(button('발급').attributes()).not.toHaveProperty('disabled');
            // 필수 항목을 누락하면 브라우저가 입력란을 검증하고 발급을 차단합니다.
            toast.mockClear();
            const invalid = vi.fn();
            screen.get('form.hub-plate__certificate').element.addEventListener('invalid', invalid, true);
            await screen.get('[aria-label="소독내용"] input[value="차량 외부 소독"]').setValue(false);
            await screen.get('[aria-label="소독내용"] input[value="운전자 소독"]').setValue(false);
            await button('발급').trigger('click');
            expect(invalid).toHaveBeenCalled();
            expect(screen.get('[aria-label="성명"]').element.validity.valueMissing).toBe(true);
            expect(screen.get('[aria-label="연락처"]').element.validity.valueMissing).toBe(true);
            expect(screen.get('[aria-label="도착지"]').element.validity.valueMissing).toBe(true);
            expect(screen.get('[aria-label="소독내용"] input[value="차량 내부 소독"]').element.validity.valueMissing).toBe(true);
            expect(toast).not.toHaveBeenCalled();
            expect(button('완료 확인 및 발급')).toBeUndefined();
            expect(post).not.toHaveBeenCalled();
            await screen.get('[aria-label="도착지"]').setValue('101');
            await screen.get('[aria-label="소독내용"] input[value="차량 외부 소독"]').setValue(true);
            await button('발급').trigger('click');
            expect(screen.get('[aria-label="성명"]').element.validity.valueMissing).toBe(true);
            await screen.get('[aria-label="성명"]').setValue('합성 운전자');
            await button('발급').trigger('click');
            expect(screen.get('[aria-label="연락처"]').element.validity.valueMissing).toBe(true);
            expect(toast).not.toHaveBeenCalled();
            expect(button('완료 확인 및 발급')).toBeUndefined();
            expect(post).not.toHaveBeenCalled();
            await screen.get('[aria-label="연락처"]').setValue('01012345678');
            await screen.get('[aria-label="소독지역"] input[value="관리지역"]').setValue(true);
            expect(screen.find('[aria-label="차량 용도"]').exists()).toBe(false);
            expect(screen.get('.hub-plate__paper').text()).toContain('차량 용도—');
            await button('발급').trigger('click');
            await button('완료 확인 및 발급').trigger('click');
            await flushPromises();
            expect(post).toHaveBeenNthCalledWith(1, '/hub/visits', expect.objectContaining({ recognitionId: 31 }));
            expect(post).toHaveBeenNthCalledWith(2, '/hub/visits/73/disinfection-completion', expect.objectContaining({
                driverName: '합성 운전자',
                driverPhone: '010-1234-5678',
                routeFrom: '합성 시설',
                destinationFacilityId: 101,
            }));
            expect(post.mock.calls[1][1]).not.toHaveProperty('vehicleType');
            expect(screen.get('.hub-plate__paper').text()).toContain('TEST-73');
            expect(screen.get('.hub-plate__paper').text()).toContain('합**');
            expect(screen.get('.hub-plate__paper').text()).toContain('010-****-5678');
            expect(screen.get('.hub-plate__paper').text()).toContain('차량 용도—');
        } finally {
            screen.unmount();
        }
    });

    it('미등록 방문을 거부하고 이후 상세 조회에서도 저장된 거부 상태를 복원한다', async () => {
        const event = { recognitionId: 32, plateNumber: '00가0006', registered: false,
            recognizedAt: '2026-12-21T09:00:00+09:00', recognitionStatus: 'SUCCESS' };
        let detail = { ...event, visitId: 74, entryResult: 'WAITING', result: 'SUCCESS' };
        vi.spyOn(operations, 'subscribePlateEvents').mockReturnValue({ close: vi.fn() });
        vi.spyOn(operations, 'getData').mockImplementation(async (path) =>
            path === '/hub/plate-events' ? { events: [event] } : detail);
        const patch = vi.spyOn(api, 'patch').mockImplementation(async (path, body) => {
            detail = { ...detail, manualDecision: body.decision, manualDecisionReason: body.reason };
            return { data: { entryId: 74, manualDecision: 'REJECTED',
                reason: body.reason, gateCommand: 'HOLD', entryResult: 'WAITING' } };
        });
        let screen = mount(HubPlateRecognitionView, { props: { facility: '합성 시설', facilityId: 1 } });
        try {
            const button = (text) => screen.findAll('button').find((item) => item.text() === text);
            await flushPromises();
            await screen.get('[aria-label="출입 사유"]').setValue('합성 거부 사유');
            await button('거부').trigger('click');
            await screen.get('.app-confirm-dialog__button--primary').trigger('click');
            await flushPromises();
            expect(patch).toHaveBeenCalledExactlyOnceWith('/hub/visits/74/entry-decision', {
                decision: 'REJECTED', reason: '합성 거부 사유',
            });
            expect(screen.get('.hub-plate__admission [role="status"]').text()).toBe('출입 거부');
            screen.unmount();
            screen = mount(HubPlateRecognitionView, { props: { facility: '합성 시설', facilityId: 1 } });
            await flushPromises();
            expect(screen.get('.hub-plate__admission [role="status"]').text()).toBe('출입 거부');
            expect(screen.get('[aria-label="출입 사유"]').element.value).toBe('합성 거부 사유');
            expect(screen.get('[aria-label="출입 사유"]').attributes()).toHaveProperty('disabled');
            expect(button('발급').attributes()).toHaveProperty('disabled');
            expect(button('차량번호 정정').attributes()).toHaveProperty('disabled');
        } finally {
            screen.unmount();
        }
    });

    it.each([true, false])('저신뢰도 번호도 등록 여부(%s)에 따라 바로 업무를 진행한다', async (matched) => {
        const event = { recognitionId: 33, plateNumber: '00가0007', registered: matched,
            recognizedAt: '2026-12-21T09:00:00+09:00', recognitionStatus: 'LOW_CONFIDENCE' };
        const detail = { ...event, visitId: 75, entryResult: 'WAITING', result: 'LOW_CONFIDENCE', correctedPlate: null };
        vi.spyOn(operations, 'subscribePlateEvents').mockReturnValue({ close: vi.fn() });
        vi.spyOn(operations, 'getData').mockImplementation(async (path) => path === '/hub/plate-events'
            ? { events: [event] } : detail);
        const screen = mount(HubPlateRecognitionView, { props: { facility: '합성 시설', facilityId: 1 } });
        try {
            await flushPromises();
            // 등록 차량은 바로 필증을 작성하고, 미등록 차량은 관리자 판정을 기다립니다.
            const badge = screen.get('.hub-plate__result-meta .vehicle-register__badge');
            expect(badge.text()).toBe(matched ? '등록됨' : '미등록');
            expect(badge.classes().includes('vehicle-register__badge--danger')).toBe(!matched);
            expect(screen.get('.hub-plate__result').text()).not.toContain('실제 번호를 확인');
            expect(screen.find('.hub-plate__admission form').exists()).toBe(!matched);
            expect(screen.get('.hub-plate__issue').element.disabled).toBe(!matched);
        } finally {
            screen.unmount();
        }
    });

    // Mock 판정의 실패와 재시도 과정에서 동일 요청을 중복 실행하지 않고, 정정된 다른 차량에 승인 상태를 넘기지 않습니다.
    it('미등록 판정 저장 실패와 재시도 및 번호 정정 후 승인 초기화를 처리한다', async () => {
        vi.stubEnv('VITE_API_MODE', 'demo');
        sessionStorage.setItem(hubPlateDemo.DEMO_PLATE_CORRECTION_KEY, '00가 0001');
        sessionStorage.removeItem(hubPlateDemo.DEMO_ADMISSION_KEY);
        const pending = Promise.withResolvers();
        const submit = vi.spyOn(hubPlateDemo, 'submitDemoAdmission').mockReturnValueOnce(pending.promise);
        let screen = mount(HubPlateRecognitionView, { props: { facility: '합성 시설' } });
        try {
            const button = (text) => screen.findAll('button').find((item) => item.text() === text);
            await screen.get('[aria-label="출입 사유"]').setValue('합성 사유');
            await screen.get('.hub-plate__admission form').trigger('submit');
            const confirm = () => screen.get('.app-confirm-dialog__button--primary');
            await confirm().trigger('click');
            await confirm().trigger('click');
            expect(submit).toHaveBeenCalledTimes(1);
            pending.reject(new Error('Mock 저장 실패'));
            await flushPromises();
            expect(screen.get('.ops-confirm-dialog').text()).toContain('출입 판정을 저장하지 못했습니다.');
            expect(screen.get('.hub-plate__issue').attributes()).toHaveProperty('disabled');
            expect(screen.get('[aria-label="도착지"]').element.value).toBe('');
            await confirm().trigger('click');
            await flushPromises();
            expect(screen.get('.hub-plate__admission [role="status"]').text()).toBe('출입 승인');
            expect(screen.get('.hub-plate__issue').attributes()).not.toHaveProperty('disabled');
            expect(screen.get('[aria-label="출입 사유"]').attributes()).toHaveProperty('disabled');
            // 승인 저장 성공 후 도착지와 수동 필증 항목을 작성할 수 있고, 다른 번호로 정정하면 입력값을 초기화합니다.
            expect(screen.get('[aria-label="도착지"]').element.value).toBe('');
            expect(screen.get('[aria-label="도착지"]').attributes()).not.toHaveProperty('disabled');
            await screen.get('[aria-label="도착지"]').setValue('102');
            await screen.get('[aria-label="성명"]').setValue('합성 운전자');
            await screen.get('[aria-label="소독내용"] input[value="기타 소독"]').setValue(true);
            await screen.get('[aria-label="기타 소독 내용"]').setValue('합성 소독 내용');
            expect(screen.find('.hub-plate__save').exists()).toBe(false);
            await button('차량번호 정정').trigger('click');
            await screen.get('[aria-label="차량번호 정정 입력"]').setValue('00가 0002');
            await screen.get('#plate-correction-form').trigger('submit');
            await flushPromises();
            expect(screen.get('.hub-plate__admission [role="status"]').text()).toBe('판정 대기');
            expect(screen.get('.hub-plate__issue').attributes()).toHaveProperty('disabled');
            expect(screen.get('[aria-label="출입 사유"]').attributes()).not.toHaveProperty('disabled');
            expect(screen.get('[aria-label="도착지"]').element.value).toBe('');
            expect(screen.get('[aria-label="성명"]').element.value).toBe('');
            expect(screen.get('[aria-label="기타 소독 내용"]').element.value).toBe('');
        } finally {
            screen.unmount();
            sessionStorage.removeItem(hubPlateDemo.DEMO_PLATE_CORRECTION_KEY);
            sessionStorage.removeItem(hubPlateDemo.DEMO_ADMISSION_KEY);
        }
    });

    // 동일 이벤트에서 상세를 다시 받더라도 사용자가 입력 중인 정정값은 유지합니다.
    it('동일 인식의 정정된 상세를 재조회하고 작성 중인 차량번호는 보존한다', async () => {
        vi.useFakeTimers();
        const event = { recognitionId: 22, plateNumber: '00가0001', registered: false,
            recognitionStatus: 'LOW_CONFIDENCE', recognizedAt: '2026-12-17T09:00:01+09:00' };
        const detail = vi.fn().mockResolvedValueOnce({ plateNumber: '00가0001', registered: false })
            .mockResolvedValueOnce({ plateNumber: '00가0002', recognizedPlate: '00가0001',
                correctedPlate: '00가0002', registered: true });
        vi.spyOn(operations, 'getData').mockImplementation(async (path) => {
            if (path === '/hub/plate-events') return { events: [event] };
            if (path === '/hub/camera-streams') return { cameras: [] };
            return detail();
        });
        const screen = mount(HubPlateRecognitionView, { props: { facility: '합성 시설', facilityId: 1 } });
        try {
            await flushPromises();
            await screen.findAll('button').find((btn) => btn.text() === '차량번호 정정').trigger('click');
            await screen.get('[aria-label="차량번호 정정 입력"]').setValue('00가0003');
            await vi.advanceTimersByTimeAsync(5000);
            await flushPromises();
            expect(detail).toHaveBeenCalledTimes(2);
            expect(screen.get('[aria-label="차량번호 정정 입력"]').element.value).toBe('00가0003');
            await screen.findAll('button').find((btn) => btn.text() === '취소').trigger('click');
            expect(screen.get('.hub-plate__number').text()).toBe('00가0002');
            expect(screen.get('.hub-plate__result-meta').text()).toContain('등록됨');
            expect(screen.get('.hub-plate__paper').text()).toContain('차량번호00가0002');
        } finally {
            screen.unmount();
        }
    });

    // 소독필증 작성 카드에서는 저장 버튼을 노출하지 않고 번호판 정정 시 중복 저장 없이 결과를 토스트로 안내합니다.
    it('소독필증 작성 카드에 저장 버튼을 표시하지 않고 번호 정정 저장 중 GIF와 토스트를 안내한다', async () => {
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
            if (path === '/hub/plate-recognitions/12') return { hasVisitDraft: true, visitId: 19, routeFrom: '이전 출발지', destinationFacilityId: 103, routeTo: '이전 도착지' };
            return { items: [], pageInfo: { totalPages: 1 } };
        });
        let finish;
        const patch = vi.spyOn(api, 'patch').mockReturnValue(new Promise((resolve) => { finish = resolve; }));
        const screen = mount(HubPlateRecognitionView, { props: { facility: '합성 시설', facilityId: 1 } });
        await flushPromises();
        expect(screen.find('.hub-plate__save').exists()).toBe(false);
        expect(screen.find('#plate-visit-draft').exists()).toBe(false);
        expect(screen.get('[aria-label="차량 이동 경로"]').text()).toContain('합성 시설');
        expect(screen.get('[aria-label="차량 이동 경로"]').text()).not.toContain('이전 출발지');
        expect(screen.get('[aria-label="도착지"]').element.value).toBe('103');
        expect(screen.get('[aria-label="도착지"] option[value="103"]').text()).toBe('이전 도착지');
        await screen.findAll('button').find((item) => item.text() === '차량번호 정정').trigger('click');
        await screen.get('[aria-label="차량번호 정정 입력"]').setValue('합성 정정차량');
        await screen.get('#plate-correction-form').trigger('submit');
        await screen.get('#plate-correction-form').trigger('submit');
        expect(patch).toHaveBeenCalledTimes(1);
        expect(patch).toHaveBeenCalledWith('/hub/visits/19', { plateNumber: '합성 정정차량' });
        expect(screen.get('[aria-label="소독필증 작업 처리 중"] img').attributes('src')).toContain('session-loading.gif');
        expect(toast).not.toHaveBeenCalled();
        finish({ data: { registered: true, plateNumber: '합성 정정차량' } });
        await flushPromises();
        expect(toast).toHaveBeenCalledWith('차량번호를 정정했습니다.');
        expect(screen.text()).not.toContain('차량번호를 정정했습니다.');
        screen.unmount();
    });

    // 발급 확인 이후에만 저장/발급하고, 실패하면 진행중을 유지한 채 같은 요청으로 재시도합니다.
    it('작성 중인 인식 건을 발급하고 성공 응답을 받은 뒤 완료를 표시한다', async () => {
        const toast = vi.spyOn(feedback, 'showToast').mockImplementation(() => {});
        const recognitionEvent = {
            eventId: 12, recognitionId: 12, plateNumber: '합성 차량',
            recognizedAt: '2026-12-10T12:00:00+09:00', recognitionStatus: 'SUCCESS', registered: true,
        };
        let issuedCertificateId;
        const savedRegion = { disinfectionZoneType: '발생지, 위험지역, 관리지역, 기타', regionName: '합성 방역 구역' };
        const facilityAddress = '충청남도 홍성군 홍북읍 합성로 12';
        vi.spyOn(operations, 'getData').mockImplementation(async (path) => {
            if (path === '/hub/plate-events') return { events: [recognitionEvent] };
            if (path === '/hub/plate-recognitions/12') return {
                hasVisitDraft: false, destinationFacilityId: 103, routeTo: '이전 도착지', certificateId: issuedCertificateId,
            };
            if (path === '/hub/disinfection-certificates/28') return {
                certificateNo: 'TEST-28', disinfectionNote: '차량 외부 소독, 기타 소독 (합성 소독 내용)',
                routeFrom: '합성 시설', routeTo: '합성 목적지', region: '시설 소재지', facilityAddress, ...savedRegion,
            };
            return { items: [], pageInfo: { totalPages: 1 } };
        });
        const firstIssue = Promise.withResolvers();
        const submit = vi.spyOn(operations, 'postData')
            .mockResolvedValueOnce({ visitId: 19 })
            .mockReturnValueOnce(firstIssue.promise)
            .mockResolvedValueOnce({ certificateId: 28, certificateNo: 'TEST-28', facilityAddress, ...savedRegion });
        const screen = mount(HubPlateRecognitionView, {
            props: { facility: '합성 시설', facilityId: 1, facilityAddress: '충청남도 홍성군 홍북읍 합성로 12' }, attachTo: document.body,
        });
        await flushPromises();
        toast.mockClear();
        const button = (text) => screen.findAll('button').find((item) => item.text() === text);
        // API 모드에서도 중복 선택한 소독내용을 완료 요청에 같이 전달합니다.
        // 실제 모드에서도 기본 선택된 두 항목을 원하는 대로 변경할 수 있습니다.
        expect(screen.get('[aria-label="소독내용"] input[value="차량 외부 소독"]').element.checked).toBe(true);
        expect(screen.get('[aria-label="소독내용"] input[value="운전자 소독"]').element.checked).toBe(true);
        expect(screen.get('[aria-label="도착지"]').element.value).toBe('103');
        const choice = screen.get('[aria-label="도착지"]');
        choice.element.value = '';
        await choice.trigger('change');
        await button('발급').trigger('click');
        expect(screen.get('[aria-label="도착지"]').element.validity.valid).toBe(false);
        expect(button('완료 확인 및 발급')).toBeUndefined();
        expect(submit).not.toHaveBeenCalled();
        await screen.get('[aria-label="도착지"]').setValue('102');
        await screen.get('[aria-label="소독내용"] input[value="운전자 소독"]').setValue(false);
        await screen.get('[aria-label="소독내용"] input[value="차량 외부 소독"]').setValue(false);
        await button('발급').trigger('click');
        expect(screen.get('[aria-label="소독내용"] input[value="차량 내부 소독"]').element.validity.valueMissing).toBe(true);
        expect(button('완료 확인 및 발급')).toBeUndefined();
        expect(submit).not.toHaveBeenCalled();
        await screen.get('[aria-label="소독내용"] input[value="기타 소독"]').setValue(true);
        await button('발급').trigger('click');
        expect(screen.get('[aria-label="기타 소독 내용"]').element.validity.valueMissing).toBe(true);
        expect(toast).not.toHaveBeenCalled();
        expect(button('완료 확인 및 발급')).toBeUndefined();
        expect(submit).not.toHaveBeenCalled();
        await screen.get('[aria-label="소독내용"] input[value="차량 외부 소독"]').setValue(true);
        await screen.get('[aria-label="기타 소독 내용"]').setValue('합성 소독 내용');
        // 발급 전에는 항목을 선택해도 주소와 구분자가 표시되지 않습니다.
        const zones = screen.get('[aria-label="소독지역"]');
        expect(zones.text()).not.toContain('충청남도 홍성군 홍북읍');
        expect(zones.text()).not.toContain('|');
        await zones.get('input[value="기타"]').setValue(true);
        await screen.get('input[type="checkbox"][value="관리지역"]').setValue(true);
        await screen.get('input[type="checkbox"][value="위험지역"]').setValue(true);
        await screen.get('input[type="checkbox"][value="발생지"]').setValue(true);
        const regionInput = screen.get('[aria-label="기타 소독지역"]');
        expect(regionInput.element.value).toBe('');
        expect(zones.text()).not.toContain('충청남도 홍성군 홍북읍');
        expect(zones.text()).not.toContain('|');
        expect(regionInput.element.placeholder).toBe('기타 내용 입력');
        await regionInput.setValue('   ');
        await button('발급').trigger('click');
        expect(button('완료 확인 및 발급')).toBeUndefined();
        expect(submit).not.toHaveBeenCalled();
        await regionInput.setValue(savedRegion.regionName);
        expect(regionInput.element.value).toBe(savedRegion.regionName);
        expect(screen.get('[aria-label="차량 이동 경로"]').text()).toContain('합성 시설');
        await button('발급').trigger('click');
        expect(submit).not.toHaveBeenCalled();
        await button('완료 확인 및 발급').trigger('click');
        await flushPromises();
        expect(screen.get('.hub-plate__completion--pending').text()).toBe('진행중');
        firstIssue.reject(new Error());
        await flushPromises();
        expect(screen.get('.hub-plate__completion--pending').text()).toBe('진행중');
        expect(screen.get('[aria-label="도착지"]').element.value).toBe('102');
        expect(submit.mock.calls[0][0]).toBe('/hub/visits');
        expect(submit.mock.calls[0][1]).not.toHaveProperty('routeTo');
        expect(submit.mock.calls[0][1]).not.toHaveProperty('disinfectionZoneType');
        expect(submit.mock.calls[0][1]).not.toHaveProperty('regionName');
        expect(submit.mock.calls[1][0]).toBe('/hub/visits/19/disinfection-completion');
        expect(submit.mock.calls[1][1]).toMatchObject({ destinationFacilityId: 102, disinfectionNote: '차량 외부 소독, 기타 소독 (합성 소독 내용)' });
        expect(submit.mock.calls[1][1]).toMatchObject(savedRegion);
        await button('완료 확인 및 발급').trigger('click');
        await flushPromises();
        expect(submit.mock.calls[2]).toEqual(submit.mock.calls[1]);
        expect(screen.get('.hub-plate__paper').text()).toContain('소독 완료 여부완료');
        expect(screen.get('.hub-plate__paper').text()).toContain('TEST-28');
        expect(screen.get('.hub-plate__paper').text()).toContain('차량 외부 소독, 기타 소독 (합성 소독 내용)');
        expect(screen.get('.hub-plate__paper').text()).toContain('합성 시설 → 합성 목적지');
        expect(screen.get('.hub-plate__paper').text()).toContain('소독지역충청남도 홍성군 홍북읍 | 발생지, 위험지역, 관리지역, 기타(합성 방역 구역)');
        expect(button('발급').attributes()).toHaveProperty('disabled');
        screen.unmount();

        issuedCertificateId = 28;
        const restored = mount(HubPlateRecognitionView, { props: { facility: '합성 시설', facilityId: 1 } });
        await flushPromises();
        expect(restored.get('.hub-plate__paper').text()).toContain('소독지역충청남도 홍성군 홍북읍 | 발생지, 위험지역, 관리지역, 기타(합성 방역 구역)');
        restored.unmount();
    });

    // 번호판 인식·필증 작성 화면은 진입 즉시 카메라를 조회해 첫 번째 카메라 영상을 자동 연결합니다.
    it('번호판 인식·필증 작성 화면 진입 시 카메라를 자동으로 조회하고 연결한다', async () => {
        vi.spyOn(operations, 'subscribePlateEvents').mockReturnValue({ close: vi.fn() });
        const query = vi.spyOn(operations, 'getData').mockImplementation(async (path) => {
            if (path === '/hub/plate-events') return { events: [] };
            if (path === '/hub/camera-streams') {
                return { cameras: [{ cameraId: 5, cameraName: '거점 입구 카메라', streamType: 'MJPEG' }] };
            }
            return {};
        });
        const connect = vi.spyOn(operations, 'postData').mockResolvedValue({
            playbackUrl: 'https://camera.example.test/hub-live.mjpg',
        });
        const screen = mount(HubPlateRecognitionView, { props: { facility: '합성 시설', facilityId: 1 } });
        try {
            await flushPromises();
            expect(query).toHaveBeenCalledWith('/hub/camera-streams', { facilityId: 1 }, expect.any(AbortSignal));
            expect(connect).toHaveBeenCalledExactlyOnceWith('/hub/cameras/5/live-sessions?protocol=MJPEG');
            expect(screen.get('img[alt="현장 실시간 영상"]').attributes('src')).toBe('https://camera.example.test/hub-live.mjpg');
            expect(screen.findAll('button').some((button) => button.text() === '영상 닫기')).toBe(false);
            expect(screen.find('select[aria-label="현장 카메라"]').exists()).toBe(false);
            expect(screen.findAll('button').some((button) => ['영상 연결', '재연결'].includes(button.text()))).toBe(false);
            expect(screen.find('[aria-label="영상 이미지 저장"]').exists()).toBe(false);
            expect(screen.find('[aria-label="영상 크게 보기"]').exists()).toBe(true);
        } finally {
            screen.unmount();
        }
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
        expect(screen.find('button[type="submit"]').exists()).toBe(true)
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
        await screen.get('form[role="search"]').trigger('submit')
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

    // 서버 차량을 검색해 선택하고, 반환된 좌표와 시설 마커를 지도와 이벤트에서 확인합니다.
    it('합성 차량의 GPS 좌표와 시설 위치를 카카오맵에 전달한다', async () => {
        vi.useFakeTimers()
        const points = [
            { latitude: 35.774327, longitude: 128.431591 },
            { latitude: 35.696914, longitude: 128.447875 },
        ]
        const loadRouteVehicles = vi.spyOn(operations, 'loadRouteVehicles').mockResolvedValue({
            items: [{ vehicleId: 2402, plateNumber: '가상경로01', status: 'ACTIVE', region: '대구 달성군' }],
            pageInfo: { totalPages: 2, totalElements: 11 },
        })
        const getData = vi.spyOn(operations, 'getData').mockResolvedValue({
            vehicle: { plateNumber: '가상경로01', region: '대구 달성군' },
            summary: {
                totalDistanceKm: 13.28, totalDurationMin: 20,
                visitedFacilityCount: 2, biosecurityStatus: 'FULFILLED',
            },
            coordinates: points.map((point) => ({ ...point, gpsRecorded: true })),
            events: [
                {
                    ...points[0], seq: 1, occurredAt: '2026-12-16T09:30:00+09:00', eventType: 'OUT',
                    facilityType: 'CHECKPOINT', facilityName: '모의 통제초소', biosecurityLinked: true,
                },
                {
                    ...points[0], seq: 2, occurredAt: '2026-12-16T09:40:00+09:00', eventType: 'OUT',
                    facilityType: 'DISINFECTION_HUB', facilityName: '모의 거점소독시설', biosecurityLinked: true,
                },
                ...['09:50', '10:00'].map((time, index) => ({
                    ...points[1], seq: index + 3, occurredAt: `2026-12-16T${time}:00+09:00`, eventType: 'IN',
                    facilityType: 'LIVESTOCK_FACILITY', facilityName: '모의 농가', biosecurityLinked: true,
                })),
            ],
        })
        const screen = mount(AdminVehicleTracksView)
        await flushPromises()
        // 상단 조회 조건 카드에 출입 이력 조회와 같은 라벨형 검색 조건을 표시하고 목록 첫 행을 자동 선택합니다.
        const filterForm = screen.get('form.vehicle-tracks__filters-bar')
        expect(filterForm.get('.vehicle-visits__range span').text()).toBe('이동 기간')
        expect(filterForm.findAll('label').map((label) => label.element.firstChild.textContent.trim()))
            .toEqual(['지역', '차량번호'])
        // 등록 지역은 응답에 있어도 차량 목록에 표시하지 않고 등록 상태는 표시합니다.
        const catalog = screen.get('.vehicle-tracks__catalog')
        expect(catalog.get('thead').text()).toContain('등록 상태')
        expect(catalog.get('thead').text()).not.toContain('등록지역')
        expect(catalog.get('tbody').text()).toContain('등록')
        expect(catalog.get('tbody').text()).not.toContain('대구 달성군')
        expect(catalog.get('tbody tr').attributes('aria-selected')).toBe('true')
        const pagination = screen.get('[aria-label="이동 경로 차량 목록 페이지"]')
        await pagination.get('[aria-label="마지막 페이지"]').trigger('click')
        await flushPromises()
        expect(loadRouteVehicles).toHaveBeenLastCalledWith(
            expect.objectContaining({ page: 1, size: 13 }), expect.any(AbortSignal),
        )
        // 지역만 변경해도 첫 페이지로 돌아가고, 기간을 추가해도 같은 방문 지역을 유지합니다.
        await filterForm.get('select[aria-label="지역"]').setValue('대구광역시')
        await filterForm.trigger('submit')
        await flushPromises()
        expect(loadRouteVehicles).toHaveBeenLastCalledWith(
            expect.objectContaining({ page: 0, region: '대구광역시,대구' }), expect.any(AbortSignal),
        )
        await filterForm.get('[aria-label="이동 시작 일시"]').setValue('2026-12-16T09:00')
        await filterForm.get('[aria-label="이동 종료 일시"]').setValue('2026-12-16T10:00')
        await filterForm.trigger('submit')
        await flushPromises()
        const conditions = {
            from: '2026-12-16T09:00:00+09:00', to: '2026-12-16T10:00:59.999999+09:00', region: '대구광역시,대구',
        }
        expect(loadRouteVehicles).toHaveBeenLastCalledWith(
            { ...conditions, page: 0, size: 13, plateNumber: '' }, expect.any(AbortSignal),
        )
        expect(getData).toHaveBeenLastCalledWith('/admin/vehicles/2402/gps-tracks', conditions, expect.any(AbortSignal))
        expect(JSON.parse(screen.get('.kakao-map__canvas').attributes('data-path'))).toEqual(points)
        // 시설 출입은 출발·도착 분류와 관계없이 기록 시각순으로 번호를 붙입니다.
        expect(screen.get('.vehicle-tracks__events h2').text()).toBe('이동 경로')
        expect(screen.findAll('.vehicle-tracks__sequence').map((badge) => badge.text())).toEqual(['1', '2', '3', '4'])
        const marker = screen.get('[aria-label="지도 모의 거점소독시설"]')
        await marker.trigger('click')
        expect(marker.attributes('aria-pressed')).toBe('true')
        expect(screen.get('.vehicle-tracks__events tbody tr[aria-selected="true"]').text()).toContain('모의 거점소독시설')
        // 이벤트 행의 시설명 외 다른 셀을 클릭해도 동일하게 행 선택이 토글됩니다.
        await screen.get('.vehicle-tracks__events tbody tr[aria-selected="true"] td:last-child').trigger('click')
        expect(marker.attributes('aria-pressed')).toBe('false')

        loadRouteVehicles.mockResolvedValueOnce({ items: [], pageInfo: { totalElements: 0, totalPages: 0 } })
        getData.mockClear()
        await filterForm.get('[aria-label="이동 시작 일시"]').setValue('2026-12-16T10:00')
        await filterForm.trigger('submit')
        await flushPromises()
        expect(loadRouteVehicles.mock.lastCall[0].from).toBe('2026-12-16T10:00:00+09:00')
        expect(getData).not.toHaveBeenCalled()
        expect(screen.find('.kakao-map__canvas').exists()).toBe(false)
        expect(catalog.text()).toContain('조회 조건에 맞는 차량이 없습니다.')
        screen.unmount()
    })

    // 운행 시작·종료 GPS 위치는 이동 경로 표의 시작·종료 항목으로 합치고 위도·경도를 주소로 변환해 표시합니다.
    it('운행 시작·종료 GPS 위치를 이동 경로의 시작·종료로 표시하고 주소로 변환한다', async () => {
        const coord2Address = vi.fn((lng, lat, callback) => {
            if (Math.abs(lat - 35.8714) < 0.001 && Math.abs(lng - 128.6014) < 0.001) {
                callback([{ road_address: { address_name: '대구 중구 동덕로 123' } }], 'OK')
                return
            }
            if (Math.abs(lat - 35.8911) < 0.001 && Math.abs(lng - 128.6211) < 0.001) {
                callback([{ road_address: null, address: { address_name: '대구 북구 산격동 45' } }], 'OK')
                return
            }
            callback([], 'ZERO_RESULT')
        })
        window.kakao.maps.services = {
            Status: { OK: 'OK' },
            Geocoder: class {
                coord2Address = coord2Address
            },
        }
        vi.spyOn(operations, 'loadRouteVehicles').mockResolvedValue({
            items: [{ vehicleId: 2405, plateNumber: '가상운행01', status: 'ACTIVE' }],
            pageInfo: { totalElements: 1, totalPages: 1 },
        })
        vi.spyOn(operations, 'getData').mockResolvedValue({
            summary: { totalDistanceKm: 4.5, totalDurationMin: 25, visitedFacilityCount: 1, biosecurityStatus: 'FULFILLED' },
            coordinates: [
                { latitude: 35.8714, longitude: 128.6014, recordedAt: '2026-12-22T09:00:05+09:00', planId: 9, gpsRecorded: true },
                { latitude: 35.8911, longitude: 128.6211, recordedAt: '2026-12-22T09:24:00+09:00', planId: 9, gpsRecorded: true },
            ],
            events: [
                {
                    seq: 1, occurredAt: '2026-12-22T09:12:00+09:00', eventType: '시설 방문',
                    facilityName: '모의 거점소독시설', biosecurityLinked: true,
                    latitude: 35.8801, longitude: 128.6101,
                },
            ],
            trips: [
                {
                    planId: 9,
                    startedAt: '2026-12-22T09:00:05+09:00', startLatitude: 35.8714, startLongitude: 128.6014,
                    endedAt: '2026-12-22T09:25:00+09:00', endLatitude: 35.8911, endLongitude: 128.6211,
                },
            ],
        })

        const screen = mount(AdminVehicleTracksView)
        try {
            await flushPromises()
            const table = screen.get('.vehicle-tracks__events')
            expect(table.get('thead').text()).toContain('위치')
            expect(table.get('thead').text()).not.toContain('시설명')
            expect(table.findAll('.vehicle-tracks__sequence').map((badge) => badge.text()))
                .toEqual(['시작', '1', '종료'])
            const rows = table.findAll('tbody tr').map((row) => row.text())
            expect(rows[0]).toContain('대구 중구 동덕로 123')
            expect(rows[0]).toContain('–')
            expect(rows[1]).toContain('모의 거점소독시설')
            expect(rows[1]).toContain('확인')
            expect(rows[2]).toContain('대구 북구 산격동 45')
            expect(rows[2]).toContain('–')
            expect(coord2Address).toHaveBeenCalledTimes(2)
            expect(screen.get('[aria-label="지도 대구 중구 동덕로 123"]').text()).toBe('시작')
            expect(screen.get('[aria-label="지도 모의 거점소독시설"]').text()).toBe('1')
            expect(screen.get('[aria-label="지도 대구 북구 산격동 45"]').text()).toBe('종료')
            expect(screen.find('[aria-label="GPS 시작점"]').exists()).toBe(false)
            expect(screen.find('[aria-label="GPS 끝점"]').exists()).toBe(false)
        } finally {
            delete window.kakao.maps.services
            screen.unmount()
        }
    })

    it('거점 인식으로 자동 시작된 운행은 같은 위치에서 시작과 경유를 모두 선택할 수 있다', async () => {
        const point = { latitude: 36.6013, longitude: 126.6608 }
        const gpsPoint = { latitude: 36.61, longitude: 126.67 }
        const nextGpsPoint = { latitude: 36.62, longitude: 126.68 }
        const recordedAt = '2026-12-22T09:00:00+09:00'
        const facilityName = '가상 거점소독시설'
        vi.spyOn(operations, 'loadRouteVehicles').mockResolvedValue({
            items: [{ vehicleId: 2407, plateNumber: '가상운행03', status: 'ACTIVE' }],
            pageInfo: { totalElements: 1, totalPages: 1 },
        })
        vi.spyOn(operations, 'getData').mockResolvedValue({
            summary: { totalDistanceKm: 0, totalDurationMin: 0, visitedFacilityCount: 1, biosecurityStatus: 'NONE' },
            coordinates: [
                { ...gpsPoint, recordedAt: '2026-12-22T09:01:00+09:00', planId: 13, gpsRecorded: true },
                { ...nextGpsPoint, recordedAt: '2026-12-22T09:02:00+09:00', planId: 13, gpsRecorded: true },
            ],
            events: [{
                ...point, seq: 1, planId: 13, occurredAt: recordedAt,
                eventType: '이동 시작', eventCode: 'DEPARTURE', facilityName, biosecurityLinked: true,
            }],
            trips: [{
                planId: 13, startedAt: recordedAt, startLatitude: point.latitude, startLongitude: point.longitude,
                startFacilityName: facilityName, endedAt: null,
            }],
        })
        const screen = mount(AdminVehicleTracksView)
        try {
            await flushPromises()
            const table = screen.get('.vehicle-tracks__events')
            const rows = table.findAll('tbody tr')
            expect(table.findAll('.vehicle-tracks__sequence').map((badge) => badge.text())).toEqual(['시작', '1'])
            expect(rows[0].text()).toContain(facilityName)
            expect(rows[1].text()).toContain(facilityName)
            expect(rows[1].text()).toContain('확인')
            const start = screen.get(`[aria-label="지도 시작 ${facilityName}"]`)
            const visit = screen.get(`[aria-label="지도 ${facilityName}"]`)
            expect(visit.text()).toBe('1')
            expect(start.attributes('data-tone')).toBe('green')
            expect(visit.attributes('data-tone')).toBe('blue')
            expect(start.element.style.getPropertyValue('--marker-offset-y')).toBe('-16px')
            expect(visit.element.style.getPropertyValue('--marker-offset-y')).toBe('16px')
            const paths = JSON.parse(screen.get('.kakao-map__canvas').attributes('data-paths'))
            expect(paths[0].points).toEqual([gpsPoint, nextGpsPoint])
            await start.trigger('click')
            expect(rows[0].attributes('aria-selected')).toBe('true')
            await visit.trigger('click')
            expect(rows[1].attributes('aria-selected')).toBe('true')
            expect(start.attributes('aria-pressed')).toBe('false')
        } finally {
            screen.unmount()
        }
    })

    it('한 위치에 머문 운행도 시작과 종료를 각각 표시하고 좌표가 없어도 시각을 유지한다', async () => {
        const point = { latitude: 36.4, longitude: 127.3 }
        vi.spyOn(operations, 'loadRouteVehicles').mockResolvedValue({
            items: [{ vehicleId: 2411, plateNumber: '합성운행', status: 'ACTIVE' }],
            pageInfo: { totalElements: 1, totalPages: 1 },
        })
        vi.spyOn(operations, 'getData').mockResolvedValue({
            summary: { totalDistanceKm: 0, totalDurationMin: 10, visitedFacilityCount: 0 },
            coordinates: [{ ...point, planId: 31, gpsRecorded: true, recordedAt: '2026-12-22T09:00:00+09:00' }],
            events: [],
            trips: [
                {
                    planId: 31, startedAt: '2026-12-22T09:00:00+09:00', endedAt: '2026-12-22T09:10:00+09:00',
                    startLatitude: point.latitude, startLongitude: point.longitude,
                    endLatitude: point.latitude, endLongitude: point.longitude,
                },
                { planId: 32, startedAt: '2026-12-22T10:00:00+09:00', endedAt: '2026-12-22T10:05:00+09:00' },
            ],
        })
        const screen = mount(AdminVehicleTracksView)
        try {
            await flushPromises()
            const rows = screen.get('.vehicle-tracks__events').findAll('tbody tr')
            expect(rows.map((row) => row.get('.vehicle-tracks__sequence').text())).toEqual(['시작', '종료', '시작', '종료'])
            expect(rows[0].text()).toContain('09:00')
            expect(rows[1].text()).toContain('09:10')
            expect(rows[2].text()).toContain('위치 미수집')
            expect(rows[3].text()).toContain('위치 미수집')
            const markers = screen.findAll('.kakao-map__canvas [aria-pressed]')
            expect(markers.map((marker) => marker.text())).toEqual(['시작', '종료'])
            for (const [index, marker] of markers.entries()) {
                await marker.trigger('click')
                expect(rows[index].attributes('aria-selected')).toBe('true')
            }
        } finally {
            screen.unmount()
        }
    })

    it('여러 운행의 경유지 순번을 초기화하고 지도 경로선을 각각 표시한다', async () => {
        const boundary = '2026-12-22T10:00:00+09:00'
        const firstPath = [{ latitude: 36.5, longitude: 126.6 }, { latitude: 36.62, longitude: 126.6 }]
        const secondPath = [{ latitude: 36.65, longitude: 126.6 }, { latitude: 36.7, longitude: 126.6 }]
        vi.spyOn(operations, 'loadRouteVehicles').mockResolvedValue({
            items: [{ vehicleId: 2408, plateNumber: '가상운행04', status: 'ACTIVE' }],
            pageInfo: { totalElements: 1, totalPages: 1 },
        })
        vi.spyOn(operations, 'getData').mockResolvedValue({
            summary: { totalDistanceKm: 10, totalDurationMin: 120, visitedFacilityCount: 5, biosecurityStatus: 'NONE' },
            coordinates: [
                ...firstPath.map((point) => ({ ...point, planId: 21, gpsRecorded: true })),
                ...secondPath.map((point) => ({ ...point, planId: 22, gpsRecorded: true })),
            ],
            events: [
                [21, '09:10', '첫 운행 경유지 A'],
                [21, '09:20', '첫 운행 경유지 B'],
                [21, '09:25', '첫 운행 도착 시설', 'ARRIVAL'],
                [21, '09:30', '첫 운행 경유지 C'],
                [22, '10:00', '두 번째 운행 경유지 A'],
                [22, '10:10', '두 번째 운행 경유지 B'],
            ].map(([planId, time, facilityName, eventCode], index) => ({
                seq: index + 1, planId, occurredAt: `2026-12-22T${time}:00+09:00`,
                facilityName, eventCode, latitude: 36.6 + index * 0.01, longitude: 126.6, biosecurityLinked: true,
            })),
            trips: [
                {
                    planId: 21, startedAt: '2026-12-22T09:00:00+09:00', startLatitude: 36.5, startLongitude: 126.6,
                    endedAt: boundary, endLatitude: 36.62, endLongitude: 126.6,
                },
                {
                    planId: 22, startedAt: boundary, startLatitude: 36.65, startLongitude: 126.6,
                    endedAt: '2026-12-22T11:00:00+09:00', endLatitude: 36.7, endLongitude: 126.6,
                },
            ],
        })
        const screen = mount(AdminVehicleTracksView)
        try {
            await flushPromises()
            expect(screen.findAll('.vehicle-tracks__sequence').map((badge) => badge.text()))
                .toEqual(['시작', '1', '2', '3', '4', '종료', '시작', '1', '2', '종료'])
            expect(screen.get('[aria-label="지도 첫 운행 도착 시설"]').text()).toBe('3')
            expect(screen.get('[aria-label="지도 첫 운행 경유지 C"]').text()).toBe('4')
            expect(screen.get('[aria-label="지도 두 번째 운행 경유지 A"]').text()).toBe('1')
            const paths = JSON.parse(screen.get('.kakao-map__canvas').attributes('data-paths'))
            expect(paths.map(({ points }) => points)).toEqual([firstPath, secondPath])
            expect(paths[0].color).not.toBe(paths[1].color)
            expect(screen.get('[aria-label="이동 경로 범례"]').text()).toContain('1회차 경로')
            expect(screen.get('[aria-label="이동 경로 범례"]').text()).toContain('2회차 경로')
        } finally {
            screen.unmount()
        }
    })

    it('운행이 여러 건이어도 회차별 경로 색상이 반복되지 않는다', async () => {
        const tripCount = 12
        const coordinates = Array.from({ length: tripCount }, (_, index) => [
            { planId: index + 1, latitude: 36.5 + index * 0.02, longitude: 126.6, gpsRecorded: true },
            { planId: index + 1, latitude: 36.51 + index * 0.02, longitude: 126.61, gpsRecorded: true },
        ]).flat()
        vi.spyOn(operations, 'loadRouteVehicles').mockResolvedValue({
            items: [{ vehicleId: 2409, plateNumber: '가상운행05', status: 'ACTIVE' }],
            pageInfo: { totalElements: 1, totalPages: 1 },
        })
        vi.spyOn(operations, 'getData').mockResolvedValue({
            summary: { totalDistanceKm: 10, totalDurationMin: 120, visitedFacilityCount: 0, biosecurityStatus: 'NONE' },
            coordinates, events: [], trips: [],
        })
        const screen = mount(AdminVehicleTracksView)
        try {
            await flushPromises()
            const paths = JSON.parse(screen.get('.kakao-map__canvas').attributes('data-paths'))
            expect(paths).toHaveLength(tripCount)
            expect(new Set(paths.map((path) => path.color)).size).toBe(tripCount)
            expect(screen.get('[aria-label="이동 경로 범례"]').text()).toContain('12회차 경로')
        } finally {
            screen.unmount()
        }
    })

    it('시설 대체 좌표는 마커에만 사용하고 GPS 경로선에서 제외한다', async () => {
        const reported = [{ latitude: 36.5, longitude: 126.6 }, { latitude: 36.53, longitude: 126.61 }]
        const facilities = [{ latitude: 36.7, longitude: 126.8 }, { latitude: 36.8, longitude: 126.9 }]
        vi.spyOn(operations, 'loadRouteVehicles').mockResolvedValue({
            items: [{ vehicleId: 2410, plateNumber: '가상운행06', status: 'ACTIVE' }],
            pageInfo: { totalElements: 1, totalPages: 1 },
        })
        vi.spyOn(operations, 'getData').mockResolvedValue({
            summary: { totalDistanceKm: 10, totalDurationMin: 20, visitedFacilityCount: 2, biosecurityStatus: 'NONE' },
            coordinates: [
                ...reported.map((point) => ({ ...point, planId: 1, gpsRecorded: true })),
                ...facilities.map((point) => ({ ...point, planId: 2, gpsRecorded: false })),
            ],
            events: facilities.map((point, index) => ({
                ...point, seq: index + 1, planId: 2, occurredAt: `2026-12-22T10:0${index}:00+09:00`,
                facilityName: `모의 시설 ${index + 1}`, biosecurityLinked: true,
            })),
            trips: [],
        })
        const screen = mount(AdminVehicleTracksView)
        try {
            await flushPromises()
            const paths = JSON.parse(screen.get('.kakao-map__canvas').attributes('data-paths'))
            expect(paths.map(({ points }) => points)).toEqual([reported])
            expect(screen.get('[aria-label="지도 모의 시설 1"]').text()).toBe('1')
            expect(screen.get('[aria-label="지도 모의 시설 2"]').text()).toBe('2')
        } finally {
            screen.unmount()
        }
    })

    // 백엔드 응답에 trips 필드가 아직 없더라도 coordinates의 최초 GPS를 시작 위치로 표시합니다.
    it('trips 필드가 없는 응답에서도 coordinates의 최초 GPS를 시작 위치로 표시한다', async () => {
        window.kakao.maps.services = {
            Status: { OK: 'OK' },
            Geocoder: class {
                coord2Address(_lng, _lat, callback) {
                    callback([{ road_address: { address_name: '대구 달성군 논공읍 테크노대로 1' } }], 'OK')
                }
            },
        }
        vi.spyOn(operations, 'loadRouteVehicles').mockResolvedValue({
            items: [{ vehicleId: 2406, plateNumber: '가상운행02', status: 'ACTIVE' }],
            pageInfo: { totalElements: 1, totalPages: 1 },
        })
        vi.spyOn(operations, 'getData').mockResolvedValue({
            summary: { totalDistanceKm: 0, totalDurationMin: 0, visitedFacilityCount: 0, biosecurityStatus: 'NONE' },
            coordinates: [
                { latitude: 35.7712, longitude: 128.4312, recordedAt: '2026-12-22T19:40:00+09:00', planId: 12, gpsRecorded: true },
            ],
            events: [],
        })

        const screen = mount(AdminVehicleTracksView)
        try {
            await flushPromises()
            const table = screen.get('.vehicle-tracks__events')
            expect(table.findAll('.vehicle-tracks__sequence').map((badge) => badge.text())).toEqual(['시작'])
            expect(table.get('tbody tr').text()).toContain('대구 달성군 논공읍 테크노대로 1')
            expect(screen.get('.kakao-map__notice').text()).toContain('서로 다른 위치가 2개 이상')
            expect(screen.get('[aria-label="지도 대구 달성군 논공읍 테크노대로 1"]').text()).toBe('시작')
        } finally {
            delete window.kakao.maps.services
            screen.unmount()
        }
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
        // 시간대별 이동 정보가 없어도 서버의 수신 집계로 도넛을 표시하고 집계 변경을 즉시 반영합니다.
        expect(screen.get('.overview-gps__donut').text()).toContain('90.0%')
        expect(screen.find('.overview-gps__donut-chart').exists()).toBe(true)
        await screen.setProps({ data: { ...screen.props('data'), gpsSummary: { receivingCount: 15, noSignalCount: 5 } } })
        expect(screen.get('.overview-gps__donut').text()).toContain('75.0%')
        expect(screen.get('.overview-gps__counts').text()).toContain('대 (25.0%)')
        await screen.setProps({ data: { ...screen.props('data'), gpsSummary: { receivingCount: 0, noSignalCount: 0 } } })
        expect(screen.get('.overview-gps__donut').text()).toContain('—')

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

    // 차종 조건 없이 시·도와 시·군·구·차량 용도로 조회하고 목록 첫 행 상세를 자동 표시합니다.
    it('시·도와 시·군·구 및 차량 용도로 차량 등록 정보를 조회한다', async () => {
        const loadVehicles = vi.spyOn(operations, 'loadVehicles').mockResolvedValue({
            summary: {
                totalCount: 2, activeCount: 2, activeRate: 100,
                gpsEquippedCount: 2, gpsEquippedRate: 100, needsCheckCount: 0, needsCheckRate: 0,
            },
            items: [
                {
                    vehicleId: 1, plateNumber: '가상경로01',
                    vehicleType: 'VT01', region: '대구광역시 달성군', gpsEquipped: true,
                    status: 'ACTIVE', registeredAt: '2026-12-15T00:00:00+09:00',
                },
                {
                    vehicleId: 2, plateNumber: '가상경로02',
                    vehicleType: 'VT02', region: '대구광역시 군위군', gpsEquipped: true,
                    status: 'ACTIVE', registeredAt: '2026-12-15T00:00:00+09:00',
                },
            ],
            pageInfo: { totalElements: 2, totalPages: 1 },
        });
        vi.spyOn(operations, 'loadVehicle').mockResolvedValue({
            vehicleId: 1, plateNumber: '가상경로01', vehicleType: 'VT01',
            gpsEquipped: true, status: 'ACTIVE', registeredAt: '2026-12-15T00:00:00+09:00',
        });
        vi.spyOn(operations, 'loadVehicleVisits').mockResolvedValue({ items: [] });

        const screen = mount(AdminVehicleRegistration);
        await flushPromises();

        const tableText = screen.get('.vehicle-register__table').text();
        expect(tableText).toContain('차량 용도');
        expect(tableText).not.toContain('차종');
        expect(tableText).not.toContain('등록 지역');
        expect(tableText).not.toContain('대구광역시');
        expect(tableText).toContain('등록 상태');
        expect(screen.find('select[aria-label="차종"]').exists()).toBe(false);
        expect(screen.find('button[aria-label="차량 상세 닫기"]').exists()).toBe(false);
        expect(screen.get('#vehicle-register-detail').text()).toContain('가상경로01');

        await screen.get('select[aria-label="시·도"]').setValue('대구광역시');
        await screen.get('select[aria-label="시·군·구"]').setValue('달성군');
        await screen.get('select[aria-label="차량 용도"]').setValue('가축 운반');
        await screen.get('form.vehicle-register__filters').trigger('submit');
        await flushPromises();

        expect(loadVehicles).toHaveBeenLastCalledWith(
            expect.objectContaining({ region: '달성군', vehicleType: 'VT01' }),
            expect.anything(),
        );
        expect(loadVehicles.mock.lastCall[0]).not.toHaveProperty('vehicleClass');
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
        await screen.get('form[role="search"]').trigger('submit');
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
