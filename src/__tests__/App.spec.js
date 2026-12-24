import { stubKakaoMaps } from './kakaoMapsStub.js'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import App from '../App.vue'
import AdminAccountSetupDialog from '../components/AdminAccountSetupDialog.vue'
import { ElDialog } from 'element-plus'
import * as adminSession from '../api/auth.js'
import * as browserSession from '../api/client.js'
import * as driverApi from '../api/driver.js'
// 거점 종합현황은 콘솔 레이아웃 안에서 열리는 화면이며, 화면 코드는 views에 둡니다.
import HubOverviewView from '../views/HubOverviewView.vue'
import HubDetectionsView from '../views/HubDetectionsView.vue'
import { DEMO_ADMISSION_KEY, DEMO_PLATE_CORRECTION_KEY } from '../api/hubPlateDemo.js'
import { HUB_OVERVIEW } from '../api/hubOverviewDemo.js'
import router from '../router'

// CSS 클래스 대신 화면에 실제로 표시되는 버튼 문구와 표 행 문구로 클릭할 대상을 찾습니다.
const button = (wrapper, text) => wrapper.findAll('button').find((button) => button.text() === text)
const tableRow = (wrapper, text) => wrapper.findAll('tbody tr').find((row) => row.text().includes(text))

// jsdom은 차트를 그리지 않으므로 화면이 전달한 ECharts 옵션을 확인합니다.
const chartStub = { name: 'Echarts', props: ['option'], template: '<div />' }

// 두 화면에서 필증 표를 읽는 순서가 같은지 확인합니다.
const certificateLabels = [
  '필증번호', '성명', '연락처', '차량번호', '차량 용도', '차량 이동 경로',
  '소독지역', '소독시설', '소독내용', '소독 일시', '소독 완료 여부',
]

// 실제 프로젝트와 같은 경로 정의를 쓰되, 테스트의 페이지 이동은 메모리 안에서 처리합니다.
async function mountLogin(path = '/', { mode = 'demo', stubs = {}, attachTo } = {}) {
  // 기본값은 시연 모드이며, 인증 복원 테스트는 실제 로그인 화면 흐름을 사용합니다.
  vi.stubEnv('VITE_API_MODE', mode)
  const memoryRouter = createRouter({
    history: createMemoryHistory(),
    routes: router.options.routes,
  })
  await memoryRouter.push(path)
  return mount(App, { attachTo, global: { plugins: [memoryRouter], stubs: { Echarts: chartStub, ...stubs } } })
}

// 필수 계정 정보 입력 팝업이 열린 경우에만 저장하고 진행합니다.
async function completeAccountSetup(wrapper, nextPassword, currentPassword) {
  const dialog = wrapper.findComponent(AdminAccountSetupDialog)
  if (!dialog.exists()) return
  const name = wrapper.get('.ops-header__profile').text().replace(/님$/, '')
  await flushPromises()
  await dialog.get('[autocomplete="name"]').setValue(name)
  await dialog.get('[autocomplete="tel-national"]').setValue('010-0000-0000')
  // 공통 계정 입력 양식에서 비밀번호 변경은 별도 확인값이 있을 때만 수행합니다.
  if (nextPassword) {
    for (const input of dialog.findAll('[autocomplete="new-password"]')) await input.setValue(nextPassword)
    await dialog.get('[autocomplete="current-password"]').setValue(currentPassword)
  }
  await dialog.get('form').trigger('submit')
  await flushPromises()
}

beforeEach(stubKakaoMaps)
afterEach(() => vi.unstubAllGlobals())

describe('탭의 세션 복원', () => {
  afterEach(() => {
    sessionStorage.clear()
    vi.restoreAllMocks()
    vi.unstubAllEnvs()
  })

  // 응답이 늦어도 로그인 폼과 확인 문구가 나타나지 않고, 복원이 끝나면 첫 업무 화면이 열립니다.
  it('세션 확인 동안 GIF만 표시한 뒤 대시보드를 연다', async () => {
    sessionStorage.setItem('mseok.browser-tab.admin', '12345678-1234-4234-a234-123456789abc')
    const response = Promise.withResolvers()
    vi.spyOn(adminSession, 'restoreAdminLogin').mockReturnValue(response.promise)
    const wrapper = await mountLogin('/', {
      mode: 'api',
      stubs: { AdminConsole: { template: '<h1>종합현황</h1>' } },
    })

    expect(wrapper.get('main picture img').attributes('src')).toMatch(/session-loading\.gif/)
    expect(wrapper.get('main').text()).toBe('')
    expect(wrapper.find('form').exists()).toBe(false)
    response.resolve({ role: 'CONTROL_ADMIN' })
    await flushPromises()
    expect(wrapper.get('h1').text()).toBe('종합현황')
    expect(wrapper.find('picture').exists()).toBe(false)
    wrapper.unmount()
  })

  // 필수 계정 입력을 완료하지 않고 새로고침해도 종합현황 위에 모달을 다시 표시합니다.
  it('미완료 계정 정보 입력을 세션 복원 후 다시 표시한다', async () => {
    sessionStorage.setItem('mseok.browser-tab.admin', '12345678-1234-4234-a234-123456789abc')
    sessionStorage.setItem('admin-login.profile-setup-pending', 'true')
    vi.spyOn(adminSession, 'restoreAdminLogin').mockResolvedValue({ id: 'admin001', role: 'CONTROL_ADMIN' })
    const wrapper = await mountLogin('/', {
      mode: 'api',
      stubs: { AdminConsole: { template: '<h1>종합현황</h1>' } },
    })
    await flushPromises()
    expect(wrapper.get('h1').text()).toBe('종합현황')
    expect(wrapper.findComponent(AdminAccountSetupDialog).exists()).toBe(true)
    wrapper.unmount()
  })

  // 새로고침으로 세션이 복원되면 URL 쿼리 없이 sessionStorage에 저장된 직전 메뉴를 다시 엽니다.
  it('새로고침 시 sessionStorage에 저장된 직전 메뉴를 복원한다', async () => {
    sessionStorage.setItem('mseok.browser-tab.admin', '12345678-1234-4234-a234-123456789abc')
    sessionStorage.setItem('mseok.console.menu', '차량 이동 경로 조회')
    vi.spyOn(adminSession, 'restoreAdminLogin').mockResolvedValue({
      id: 'admin001', role: 'CONTROL_ADMIN', name: '테스트 관리자', organization: '테스트 기관',
    })
    const wrapper = await mountLogin('/', { mode: 'api', stubs: { AdminVehicleTracksView: true } })
    await flushPromises()

    expect(wrapper.get('h1').text()).toBe('차량 이동 경로 조회')
    expect(wrapper.vm.$route.query.menu).toBeUndefined()
    wrapper.unmount()
  })

  // 이전 탭의 식별자가 없는 새 창은 서버에 복원을 요청하지 않고 로그인 폼을 바로 표시합니다.
  it('새 창에서는 복원 요청 없이 로그인 화면을 연다', async () => {
    const restore = vi.spyOn(adminSession, 'restoreAdminLogin')
    const wrapper = await mountLogin('/', { mode: 'api' })
    await flushPromises()

    expect(wrapper.get('h1').text()).toBe('로그인')
    expect(wrapper.find('picture').exists()).toBe(false)
    expect(restore).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  // 인증과 차량 조회가 모두 끝날 때까지 GIF를 유지하고, 복원된 운전자에게는 로그아웃 버튼을 표시합니다.
  it('운전자 세션을 복원하는 동안 관리자와 같은 GIF를 표시한다', async () => {
    sessionStorage.setItem('mseok.browser-tab.driver', '12345678-1234-4234-a234-123456789abc')
    const session = Promise.withResolvers()
    const vehicles = Promise.withResolvers()
    vi.spyOn(browserSession, 'restoreSession').mockReturnValue(session.promise)
    vi.spyOn(driverApi, 'loadDriverVehicles').mockReturnValue(vehicles.promise)
    const wrapper = await mountLogin('/driver', { mode: 'api' })

    expect(wrapper.get('main picture img').attributes('src')).toMatch(/session-loading\.gif/)
    expect(wrapper.get('main').text()).toBe('')
    session.resolve(true)
    await flushPromises()
    expect(wrapper.find('picture').exists()).toBe(true)
    vehicles.resolve([])
    await flushPromises()

    expect(wrapper.get('h1').text()).toBe('운전자 서비스')
    expect(button(wrapper, '로그아웃')).toBeDefined()
    expect(wrapper.find('picture').exists()).toBe(false)
    wrapper.unmount()
  })

  // 운전자 탭 식별자가 없는 창은 로딩을 거치지 않고 처음 화면을 표시합니다.
  it('새 창에서는 본인 인증 화면을 바로 연다', async () => {
    const restore = vi.spyOn(browserSession, 'restoreSession')
    const wrapper = await mountLogin('/driver', { mode: 'api' })
    await flushPromises()

    expect(wrapper.get('h1').text()).toBe('운전자 로그인')
    expect(wrapper.find('picture').exists()).toBe(false)
    expect(restore).not.toHaveBeenCalled()
    wrapper.unmount()
  })
})

describe('관리자 로그인', () => {
  // 앞 테스트에서 저장한 아이디가 다른 테스트의 결과에 영향을 주지 않도록 초기화합니다.
  beforeEach(() => localStorage.clear())

  // 보기 버튼이 폼을 제출하지 않고, 두 번 전환해도 입력값을 보존하는지 검사합니다.
  it('비밀번호를 표시하고 다시 가려도 입력값을 유지한다', async () => {
    const wrapper = await mountLogin()
    const password = wrapper.get('#admin-login-password')
    await password.setValue('Admin123!')
    expect(password.attributes('type')).toBe('password')
    await wrapper.get('[aria-label="비밀번호 보기"]').trigger('click')
    expect(password.attributes('type')).toBe('text')
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
    await wrapper.get('[aria-label="비밀번호 숨기기"]').trigger('click')
    expect(password.attributes('type')).toBe('password')
    expect(password.element.value).toBe('Admin123!')
    wrapper.unmount()
  })

  // 초기 화면 → 로그인 실패 → 입력 수정 → 로그인 성공 순서로 오류의 표시와 해제를 확인합니다.
  it('자격 증명이 틀릴 때만 오류를 표시하고, 성공하면 대시보드를 연다', async () => {
    const wrapper = await mountLogin()
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
    await wrapper.get('[autocomplete="username"]').setValue('admin001')
    await wrapper.get('[autocomplete="current-password"]').setValue('wrong')
    await wrapper.get('form').trigger('submit')
    expect(wrapper.get('[role="alert"]').text()).toContain('올바르지 않습니다')
    await wrapper.get('[autocomplete="current-password"]').setValue('Admin123!')
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
    await wrapper.get('form').trigger('submit')
    await completeAccountSetup(wrapper)
    expect(wrapper.get('h1').text()).toBe('종합현황')
    expect(wrapper.get('.ops-sidebar').text()).not.toContain('GPS 이동 관제')
    // 관리자 본문에는 집계와 이력을, 주요 알림은 벨 팝업에서만 표시합니다.
    expect(wrapper.get('.admin-overview').text()).toContain('전국 방역시설 현황')
    // 시연 시설의 좌표도 실제 모드와 같은 지도 컴포넌트에 표시합니다.
    expect(wrapper.find('[aria-label="전국 방역시설 위치 지도"]').exists()).toBe(true)
    expect(wrapper.get('.admin-overview').text()).not.toContain('주요 알림')
    expect(wrapper.get('.ops-header__badge').text()).toBe('3')
    await wrapper.get('[aria-label="알림"]').trigger('click')
    expect(wrapper.get('[aria-label="알림"]').attributes('aria-expanded')).toBe('true')
    expect(wrapper.get('#console-alerts').text()).toContain('방역 미이행 의심 차량 6건 발생')
    // 지표와 기간 선택은 차트에 표시하는 날짜와 데이터에 반영됩니다.
    await button(wrapper, '방역 이행률').trigger('click')
    await wrapper.get('[aria-label="통계 기간"]').setValue('3')
    await vi.dynamicImportSettled()
    expect(wrapper.get('.overview-gps__donut').text()).toContain('98.1%')
    const gpsChart = wrapper.findAllComponents(chartStub).find((item) => item.classes('overview-gps__donut-chart'))
    expect(gpsChart.props('option').series[0].data.map(({ value }) => value)).toEqual([84632, 1615])
    const chart = wrapper.findAllComponents(chartStub).find((item) => item.classes('overview-stats__chart'))
    const option = chart.props('option')
    expect(option.series[0].data).toHaveLength(3)
    expect(option.series[0].label.formatter(option.series[0].data.at(-1))).toBe('98.7%')
    wrapper.unmount()
  })

  // 두 역할 모두 필수 계정 정보가 이미 있으면 팝업 없이 진입하고 마이페이지에서 정보·비밀번호를 변경합니다.
  it.each([
    ['admin001', 'Admin123!'],
    ['hub001', 'Hub123!'],
  ])('%s 로그인 후 마이페이지에서 계정 정보와 비밀번호를 변경한다', async (id, previousPassword) => {
    const wrapper = await mountLogin()
    await wrapper.get('[autocomplete="username"]').setValue(id)
    await wrapper.get('[autocomplete="current-password"]').setValue(previousPassword)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.get('h1').text()).toBe('종합현황')
    expect(wrapper.findComponent(AdminAccountSetupDialog).exists()).toBe(false)
    await wrapper.get('.ops-header__profile').trigger('click')
    const profile = wrapper.get('#console-profile')
    expect(profile.findAll('button').map((item) => item.text())).toEqual(['로그아웃', '마이페이지'])
    await button(profile, '마이페이지').trigger('click')
    expect(wrapper.get('h1').text()).toBe('마이페이지')
    expect(wrapper.get('.ops-header__profile').attributes('aria-expanded')).toBe('false')
    const myPage = wrapper.get('.admin-profile')
    expect(myPage.findAll('input')).toHaveLength(0)
    await button(myPage, '정보 수정').trigger('click')
    expect(myPage.findAll('input')).toHaveLength(2)
    expect(myPage.text()).toContain(id)
    await myPage.get('[autocomplete="name"]').setValue('수정 테스트 사용자')
    await myPage.get('[autocomplete="tel-national"]').setValue('01000000003')
    expect(myPage.get('[autocomplete="tel-national"]').element.value).toBe('010-0000-0003')
    await myPage.get('form').trigger('submit')
    expect(myPage.text()).toContain('수정 테스트 사용자')
    expect(myPage.text()).toContain('010-0000-0003')
    expect(wrapper.get('.ops-header__profile').text()).toBe('수정 테스트 사용자님')
    await button(myPage, '비밀번호 변경').trigger('click')
    expect(myPage.findAll('input')).toHaveLength(0)
    const passwordCard = wrapper.get('.admin-profile--password')
    expect(passwordCard.findAll('input')).toHaveLength(3)
    const currentPassword = passwordCard.get('[autocomplete="current-password"]')
    await currentPassword.setValue('wrong-password')
    const [newPassword, repeatPassword] = passwordCard.findAll('[autocomplete="new-password"]')
    await newPassword.setValue('test-updated-password')
    await repeatPassword.setValue('different')
    await passwordCard.get('form').trigger('submit')
    expect(passwordCard.text()).toContain('일치하지 않습니다')
    await repeatPassword.setValue('test-updated-password')
    await passwordCard.get('form').trigger('submit')
    expect(passwordCard.text()).toContain('현재 비밀번호가 올바르지 않습니다')
    await currentPassword.setValue(previousPassword)
    await passwordCard.get('form').trigger('submit')
    expect(wrapper.find('.admin-profile--password').exists()).toBe(false)
    await button(wrapper, '로그아웃').trigger('click')
    await flushPromises()
    await wrapper.get('[autocomplete="username"]').setValue(id)
    await wrapper.get('[autocomplete="current-password"]').setValue('test-updated-password')
    await wrapper.get('form').trigger('submit')
    expect(wrapper.get('h1').text()).toBe('종합현황')
    wrapper.unmount()
  })

  // Mock 모드와 API 모드 로그인 화면에 테스트 계정 전용 UI를 분기 표시하지 않습니다.
  it('mock 모드 로그인 화면에도 테스트 계정 선택 영역을 표시하지 않는다', async () => {
    const wrapper = await mountLogin()
    expect(wrapper.find('.admin-auth__demo').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('테스트 계정 선택')
    wrapper.unmount()
  })

  // 이름이나 연락처가 비어 있는 계정으로 로그인하면 필수 계정 정보 입력 팝업을 표시합니다.
  it('필수 계정 정보가 비어 있는 계정은 로그인 직후 계정 정보 입력 팝업을 표시한다', async () => {
    vi.spyOn(adminSession, 'loginAdmin').mockResolvedValue({
      id: 'newadmin', role: 'CONTROL_ADMIN', organization: '테스트 시청', name: '', phone: '',
    })
    vi.spyOn(adminSession, 'updateAdminProfile').mockResolvedValue({
      id: 'newadmin', role: 'CONTROL_ADMIN', organization: '테스트 시청', name: '테스트 사용자', phone: '01000000002',
    })
    const wrapper = await mountLogin('/', { mode: 'api' })
    await wrapper.get('[autocomplete="username"]').setValue('newadmin')
    await wrapper.get('[autocomplete="current-password"]').setValue('Admin123!')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    const dialog = wrapper.getComponent(AdminAccountSetupDialog)
    expect(dialog.find('.el-dialog__headerbtn').exists()).toBe(false)
    expect(button(dialog, '취소')).toBeUndefined()
    const modal = dialog.getComponent(ElDialog)
    expect(modal.props('closeOnClickModal')).toBe(false)
    expect(modal.props('closeOnPressEscape')).toBe(false)
    await dialog.get('[autocomplete="name"]').setValue('테스트 사용자')
    const phone = dialog.get('[autocomplete="tel-national"]')
    await phone.setValue('01000000002')
    expect(phone.element.value).toBe('010-0000-0002')
    await dialog.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.findComponent(AdminAccountSetupDialog).exists()).toBe(false)
    expect(wrapper.get('.ops-header__profile').text()).toBe('테스트 사용자님')
    vi.restoreAllMocks()
    wrapper.unmount()
  })

  // 아이디 찾기 메뉴가 없는지 확인하고 비밀번호 재설정을 실제 화면 조작 순서대로 검증합니다.
  it('아이디 찾기 없이 본인인증 후 새 비밀번호로 로그인한다', async () => {
    const wrapper = await mountLogin()
    expect(wrapper.text()).not.toContain('아이디 찾기')
    expect(wrapper.text()).not.toContain('관리자 계정 발급은 소속 기관에 문의해주세요')
    await button(wrapper, '비밀번호 찾기').trigger('click')
    expect(wrapper.findAll('form input')).toHaveLength(1)
    await wrapper.get('[autocomplete="username"]').setValue('admin001')
    await wrapper.get('form').trigger('submit')
    expect(wrapper.get('h1').text()).toBe('본인 인증')
    expect(wrapper.find('.driver-phone').exists()).toBe(true)
    await button(wrapper, '닫기').trigger('click')
    expect(wrapper.get('[autocomplete="username"]').element.value).toBe('admin001')
    await wrapper.get('form').trigger('submit')
    await button(wrapper, '본인인증 시작').trigger('click')
    const [password, confirmation] = wrapper.findAll('[autocomplete="new-password"]')
    await password.setValue('changed-password')
    await confirmation.setValue('different')
    await wrapper.get('form').trigger('submit')
    expect(wrapper.get('.inline-feedback [role="alert"]').text()).toContain('일치하지 않습니다');
    await confirmation.setValue('changed-password')
    await wrapper.get('form').trigger('submit')
    // 재설정 결과를 공통 토스트에서 확인한 뒤 새 비밀번호로 로그인합니다.
    expect(wrapper.text()).not.toContain('비밀번호가 변경되었습니다.');
    expect([...document.querySelectorAll('.feedback-toast:has(.el-notification--success)')].some((toast) =>
      toast.textContent.includes('비밀번호가 변경되었습니다.'))).toBe(true);
    await button(wrapper, '로그인 화면으로').trigger('click')
    await wrapper.get('[autocomplete="current-password"]').setValue('changed-password')
    await wrapper.get('form').trigger('submit')
    await completeAccountSetup(wrapper)
    expect(wrapper.get('h1').text()).toBe('종합현황')
    wrapper.unmount()
  })
})

describe('화면 모드', () => {
  // 두 로그인 화면에서 전환할 모드가 표시되고 브라우저 저장값이 복원되는지 확인합니다.
  it.each(['/', '/driver'])('%s에서 전환할 모드를 표시한다', async (path) => {
    localStorage.setItem('admin-theme', 'light')
    const wrapper = await mountLogin(path)
    expect(wrapper.get('.auth-brand').attributes('alt')).toBe('BIONEX Smart Farm Biosecurity')
    expect(wrapper.get('.app-theme').attributes('data-theme')).toBe('light')
    await button(wrapper, '☾ 다크 모드').trigger('click')
    expect(wrapper.get('.app-theme').attributes('data-theme')).toBe('dark')
    expect(wrapper.get('.app-theme__toggle').text()).toContain('라이트 모드')
    expect(wrapper.find('.auth-brand').exists()).toBe(true)
    wrapper.unmount()

    const reopened = await mountLogin(path)
    expect(reopened.get('.app-theme').attributes('data-theme')).toBe('dark')
    await button(reopened, '☀ 라이트 모드').trigger('click')
    expect(reopened.get('.app-theme__toggle').text()).toContain('다크 모드')
    expect(localStorage.getItem('admin-theme')).toBe('light')
    reopened.unmount()
  })
})

describe('운전자 서비스', () => {
    afterEach(() => sessionStorage.clear());

    async function chooseDemoRoute(wrapper) {
        await flushPromises();
        await wrapper.get('.driver-operation-dialog__field select').setValue(2);
    }

    // 실제 카드에서 확인·취소 및 저장된 Mock 운행 상태를 검사합니다.
    it('운행 시작 및 종료를 확인하고 새로고침 후 상태를 복원한다', async () => {
        const wrapper = await mountLogin('/driver', {
            stubs: {
                ElDialog: {
                    props: ['modelValue'],
                    template: '<div v-if="modelValue"><slot/><slot name="footer"/></div>',
                },
            },
        });
        expect(wrapper.get('h1').text()).toBe('운전자 로그인');
        expect(button(wrapper, '닫기')).toBeUndefined();
        await button(wrapper, '본인인증 시작').trigger('click');
        await flushPromises();
        expect(wrapper.get('h1').text()).toBe('운전자 서비스');
        expect(button(wrapper, '차량 등록 >')).toBeUndefined();
        expect(button(wrapper, '이동경로 사전 등록 >')).toBeUndefined();
        await button(wrapper, '내 차량 관리 >').trigger('click');
        await flushPromises();
        await button(wrapper, '운행 시작').trigger('click');
        expect(wrapper.get('.driver-operation-dialog__message').text()).toBe('정말 운행을 시작하겠습니까?');
        await button(wrapper, '취소').trigger('click');
        expect(wrapper.get('.driver-vehicle').text()).toContain('운행 대기');
        await button(wrapper, '운행 시작').trigger('click');
        await chooseDemoRoute(wrapper);
        // 같은 확인 버튼을 연속으로 호출해도 Mock 운행 저장은 한 번만 수행합니다.
        const save = vi.spyOn(Storage.prototype, 'setItem');
        const confirm = wrapper.get('.app-confirm-dialog__button--primary');
        try {
            await Promise.all([confirm.trigger('click'), confirm.trigger('click')]);
            await flushPromises();
            expect(save.mock.calls.filter(([key]) => key === 'mseok.driver.demo-running')).toHaveLength(1);
        } finally {
            save.mockRestore();
        }
        expect(wrapper.get('.driver-vehicle').text()).toContain('운행 중');
        expect(JSON.parse(sessionStorage.getItem('mseok.driver.demo-route'))).toEqual({
            routeFrom: '김포 거점소독시설',
            routeTo: '김포 시범농장',
        });
        wrapper.unmount();
        const reopened = await mountLogin('/driver?screen=vehicles', {
            stubs: {
                ElDialog: {
                    props: ['modelValue'],
                    template: '<div v-if="modelValue"><slot/><slot name="footer"/></div>',
                },
            },
        });
        expect(reopened.get('.driver-vehicle').text()).toContain('운행 중');
        // 도착지 버튼은 선택 안내를 보여주고, 확인 후에도 진행 중인 운행을 유지합니다.
        await button(reopened, '도착지 선택').trigger('click');
        expect(reopened.get('.driver-operation-dialog__message').text()).toBe('도착지를 선택하시겠습니까?');
        await chooseDemoRoute(reopened);
        await button(reopened, '확인').trigger('click');
        expect(reopened.find('.driver-operation-dialog__message').exists()).toBe(false);
        expect(reopened.get('.driver-vehicle').text()).toContain('운행 중');
        await button(reopened, '운행 종료').trigger('click');
        expect(reopened.get('.driver-operation-dialog__message').text()).toBe('정말 운행을 종료하겠습니까?');
        await reopened.get('.app-confirm-dialog__button--primary').trigger('click');
        await flushPromises();
        expect(reopened.get('.driver-vehicle').text()).toContain('운행 대기');
        expect(sessionStorage.getItem('mseok.driver.demo-route')).toBeNull();
        reopened.unmount();
    });

    it('삭제된 운전자 등록·이동경로 화면 주소는 인증 후에도 서비스 첫 화면으로 정리한다', async () => {
        const wrapper = await mountLogin('/driver');
        await button(wrapper, '본인인증 시작').trigger('click');
        await flushPromises();
        for (const screen of ['register', 'travel']) {
            await wrapper.vm.$router.push({ path: '/driver', query: { screen } });
            await flushPromises();
            expect(wrapper.get('h1').text()).toBe('운전자 서비스');
            expect(wrapper.vm.$route.query.screen).toBeUndefined();
        }
        wrapper.unmount();
    });

    // 저장 요청이 실패하면 카드 상태를 유지하고 확인창에서 재시도할 수 있는지 검사합니다.
    it('운행 상태 변경 실패 시 기존 상태와 오류를 표시한다', async () => {
        const wrapper = await mountLogin('/driver', {
            stubs: {
                ElDialog: {
                    props: ['modelValue'],
                    template: '<div v-if="modelValue"><slot/><slot name="footer"/></div>',
                },
            },
        });
        await button(wrapper, '본인인증 시작').trigger('click');
        await flushPromises();
        await button(wrapper, '내 차량 관리 >').trigger('click');
        await flushPromises();
        const storage = vi.spyOn(Storage.prototype, 'setItem').mockImplementationOnce(() => {
            throw new Error('Mock storage failure');
        });
        try {
            await button(wrapper, '운행 시작').trigger('click');
            await chooseDemoRoute(wrapper);
            await wrapper.get('.app-confirm-dialog__button--primary').trigger('click');
            await flushPromises();
            expect(wrapper.get('.driver-vehicle').text()).toContain('운행 대기');
            expect(wrapper.text()).toContain('운행 상태를 변경하지 못했습니다.');
        } finally {
            storage.mockRestore();
            wrapper.unmount();
        }
    });

    // 본인인증 이후 소독필증과 발급 이력을 조회하고 필터와 방문 기록을 복원합니다.
    it('모의 인증 후 소독필증을 열고 발급 이력을 월별로 조회한다', async () => {
        const wrapper = await mountLogin('/driver');
        await button(wrapper, '본인인증 시작').trigger('click');
        await flushPromises();
        await button(wrapper, '소독필증 조회 >').trigger('click');
        await flushPromises();
        const certificate = wrapper.get('.disinfection-certificate');
        expect(certificate.get('img').attributes('alt')).toBe('BIONEX');
        expect(certificate.findAll('th').map((cell) => cell.text())).toEqual(certificateLabels);
        expect(certificate.text()).toContain('파주시 → 김포시');
        expect(wrapper.text()).toContain('20261210-001');
        await button(wrapper, '이전 소독필증 보기').trigger('click');
        await flushPromises();
        expect(wrapper.findAll('.driver-history__record')).toHaveLength(2);
        await wrapper.get('select').setValue('2026.11');
        await flushPromises();
        expect(wrapper.findAll('.driver-history__record')).toHaveLength(1);
        await wrapper.get('.driver-history__record').trigger('click');
        await flushPromises();
        expect(wrapper.text()).toContain('20261110-001');
        await button(wrapper, '닫기').trigger('click');
        await flushPromises();
        expect(wrapper.get('select').element.value).toBe('2026.11');
        await button(wrapper, '뒤로').trigger('click');
        await flushPromises();
        expect(wrapper.text()).toContain('20261210-001');
        await button(wrapper, '닫기').trigger('click');
        await flushPromises();
        wrapper.vm.$router.back();
        await flushPromises();
        expect(wrapper.get('h1').text()).toBe('내 소독필증');
        wrapper.vm.$router.forward();
        await flushPromises();
        expect(wrapper.get('h1').text()).toBe('운전자 서비스');
        await button(wrapper, '로그아웃').trigger('click');
        await flushPromises();
        expect(wrapper.get('h1').text()).toBe('운전자 로그인');
        await wrapper.vm.$router.push('/driver?screen=certificate');
        await flushPromises();
        expect(wrapper.get('h1').text()).toBe('운전자 로그인');
        wrapper.unmount();
    });
});

describe('역할별 종합현황', () => {
  // 거점 계정으로 직접 로그인해 역할별 메뉴 진입과 로그아웃까지 검증합니다.
  it('거점 계정으로 로그인하면 거점 메뉴를 열고 로그아웃할 수 있다', async () => {
    const wrapper = await mountLogin('/', { attachTo: document.body })
    await wrapper.get('[autocomplete="username"]').setValue('hub001')
    await wrapper.get('[autocomplete="current-password"]').setValue('Hub123!')
    await wrapper.get('form').trigger('submit')
    await completeAccountSetup(wrapper)
    expect(wrapper.get('h1').text()).toBe('종합현황')
    expect(wrapper.get('.ops-header__profile').text()).toBe('테스트 거점 관리자님')
    expect(wrapper.get('#console-profile strong').text()).toBe('거점소독시설 관리자')
    // 거점 계정에서는 전국 관리자 차트 대신 시설 운영·소독 정보가 나옵니다.
    expect(wrapper.get('.hub-overview').text()).not.toContain('소독설비 예지보전')
    expect(wrapper.get('.hub-overview').text()).toContain('최근 차량 소독 이력')
    await vi.dynamicImportSettled()
    const hourlyChart = wrapper.findAllComponents(chartStub).find((item) => item.classes('hub-hourly'))
    expect(hourlyChart.props('option').series[0].data).toHaveLength(7)
    expect(wrapper.get('.ops-sidebar').text()).toContain('번호판 인식·필증 작성')
    expect(wrapper.get('.ops-sidebar').text()).not.toContain('GPS 이동 관제')
    // 분리한 헤더와 사이드바가 부모 상태를 공유해 메뉴와 팝업을 열고 닫는지 확인합니다.
    await wrapper.get('[aria-label="메뉴 열기"]').trigger('click')
    expect(wrapper.get('.ops-sidebar').classes()).toContain('ops-sidebar--open')
    await wrapper.get('[aria-label="알림"]').trigger('click')
    expect(wrapper.get('[aria-label="알림"]').attributes('aria-expanded')).toBe('true')
    await wrapper.get('.ops-header__profile').trigger('click')
    expect(wrapper.get('[aria-label="알림"]').attributes('aria-expanded')).toBe('false')
    expect(wrapper.get('.ops-header__profile').attributes('aria-expanded')).toBe('true')
    await wrapper.get('main').trigger('click')
    expect(wrapper.get('.ops-header__profile').attributes('aria-expanded')).toBe('false')
    await wrapper.get('.ops-header__profile').trigger('click')
    await wrapper.get('.ops-console').trigger('keydown', { key: 'Escape' })
    expect(wrapper.get('.ops-sidebar').classes()).not.toContain('ops-sidebar--open')
    expect(wrapper.get('.ops-header__profile').attributes('aria-expanded')).toBe('false')

    // 1차 개발에서는 종합현황과 사이드바에 설비 화면의 진입 버튼을 표시하지 않습니다.
    expect(wrapper.get('.ops-sidebar').text()).not.toContain('소독설비 예지보전')
    expect(wrapper.get('.ops-sidebar').text()).not.toContain('소독설비 모니터링')
    expect(wrapper.get('.hub-overview').text()).not.toContain('소독설비 운영 현황')
    await button(wrapper, '번호판 인식·필증 작성').trigger('click')
    expect(wrapper.get('h1').text()).toBe('번호판 인식·필증 작성')
    // 설비 알림은 읽음으로 바뀌고 현재 화면을 유지합니다.
    await wrapper.get('[aria-label="알림"]').trigger('click')
    const equipmentAlert = wrapper.get('#console-alerts').findAll('.ops-alerts__item')
      .find((item) => item.text().includes('고압분무펌프 성능 저하 의심'))
    expect(equipmentAlert).toBeDefined()
    await equipmentAlert.trigger('click')
    expect(equipmentAlert.classes()).toContain('ops-alerts__item--read')
    expect(wrapper.get('h1').text()).toBe('번호판 인식·필증 작성')
    expect(wrapper.find('.hub-equipment').exists()).toBe(false)
    expect(wrapper.vm.$route.query.menu).toBeUndefined()
    expect(sessionStorage.getItem('mseok.console.menu')).toBe('번호판 인식·필증 작성')
    await button(wrapper, '종합현황').trigger('click')
    expect(wrapper.get('h1').text()).toBe('종합현황')
    expect(sessionStorage.getItem('mseok.console.menu')).toBeNull()
    await button(wrapper, '로그아웃').trigger('click')
    expect(wrapper.get('h1').text()).toBe('로그인')
    wrapper.unmount()
  })
})

describe('관리자 차량 등록 정보 조회', () => {
  it('목록 첫 행의 상세를 자동 표시하고 선택 해제·닫기 없이 조건별 조회를 처리한다', async () => {
    const wrapper = await mountLogin()
    await wrapper.get('[autocomplete="username"]').setValue('admin001')
    await wrapper.get('[autocomplete="current-password"]').setValue('Admin123!')
    await wrapper.get('form').trigger('submit')
    await completeAccountSetup(wrapper)
    await button(wrapper, '차량 등록 정보 조회').trigger('click')
    expect(wrapper.get('h1').text()).toBe('차량 등록 정보 조회')
    expect(wrapper.get('[aria-label="차량 등록 현황"]').text()).toContain('전체 등록 차량')
    // 차종 필터와 상세 닫기 버튼은 표시하지 않으며 목록 첫 행이 자동으로 선택됩니다.
    expect(wrapper.find('select[aria-label="차종"]').exists()).toBe(false)
    expect(wrapper.find('[aria-label="차량 상세 닫기"]').exists()).toBe(false)
    expect(wrapper.get('#vehicle-register-detail').text()).toContain('홍성 거점소독시설')
    expect(wrapper.get('#vehicle-register-detail').text()).toContain('필증번호 HSD-20261210-0284')

    // 상세에 남는 차량 용도와 달리 차종·등록 지역은 상세 항목에서 제외합니다.
    const detailLabels = wrapper.get('#vehicle-register-detail').findAll('dt').map((label) => label.text())
    expect(detailLabels).toContain('차량 용도')
    expect(detailLabels).not.toContain('차종')
    expect(detailLabels).not.toContain('등록 지역')
    // 같은 행을 다시 클릭해도 선택이 해제되지 않고 다른 행을 누르면 해당 차량으로 상세를 바꿉니다.
    await tableRow(wrapper, '83다 9012').trigger('click')
    expect(wrapper.get('#vehicle-register-detail').text()).toContain('83다 9012')
    await tableRow(wrapper, '85버 7789').trigger('click')
    expect(wrapper.get('#vehicle-register-detail').text()).toContain('미장착')

    // 번호에 공백을 입력하지 않아도 조회할 수 있고, 새 조회 결과의 첫 행이 자동으로 선택됩니다.
    await wrapper.get('input[aria-label="차량번호"]').setValue('92바3456')
    await wrapper.get('.vehicle-register__filters').trigger('submit')
    expect(wrapper.get('#vehicle-results-title').text()).toContain('총 1건')
    expect(wrapper.get('#vehicle-register-detail').text()).toContain('92바 3456')
    expect(wrapper.get('#vehicle-register-detail').text()).toContain('필증번호 HSD-20261210-0283')
    expect(wrapper.findAll('tbody tr')).toHaveLength(1)

    // 시·도와 시·군·구를 선택해 등록 상태와 함께 조회하고 초기화합니다.
    await wrapper.get('input[aria-label="차량번호"]').setValue('')
    await wrapper.get('[aria-label="시·도"]').setValue('충청남도')
    await wrapper.get('[aria-label="시·군·구"]').setValue('홍성군')
    await wrapper.get('select[aria-label="등록 상태"]').setValue('정지')
    await wrapper.get('.vehicle-register__filters').trigger('submit')
    expect(wrapper.get('#vehicle-results-title').text()).toContain('총 1건')
    expect(wrapper.findAll('tbody tr').every((row) => row.text().includes('정지'))).toBe(true)
    await button(wrapper.get('.vehicle-register__filters'), '초기화').trigger('click')
    expect(wrapper.get('#vehicle-results-title').text()).toContain('총 12건')
    expect(wrapper.get('#vehicle-register-detail').text()).toContain('83다 9012')
    wrapper.unmount()
  })
})

describe('관리자 차량 출입 이력 조회', () => {
  // 두 역할 모두 차량 용도이 표시되는 목록에서 선택한 출입 건의 필증을 열 수 있습니다.
  it.each([
    ['admin001', 'Admin123!'],
    ['hub001', 'Hub123!'],
  ])('%s 계정이 출입 건의 소독필증 미리보기를 연다', async (username, password) => {
    const wrapper = await mountLogin()
    await wrapper.get('[autocomplete="username"]').setValue(username)
    await wrapper.get('[autocomplete="current-password"]').setValue(password)
    await wrapper.get('form').trigger('submit')
    await completeAccountSetup(wrapper)
    await button(wrapper, '차량 출입 이력 조회').trigger('click')
    const visitsTable = wrapper.get('.vehicle-visits__table')
    expect(visitsTable.get('thead').text()).toContain('차량 용도')
    const rows = visitsTable.findAll('tbody tr')
    // 목록이 있으면 첫 출입 건이 자동으로 선택되어 미리보기가 열리고 닫기 X 버튼은 표시하지 않습니다.
    expect(wrapper.find('[aria-label="소독필증 미리보기 닫기"]').exists()).toBe(false)
    expect(rows[0].attributes('aria-selected')).toBe('true')
    expect(wrapper.get('.vehicle-register__body--expanded > .vehicle-register__detail').text())
      .toContain('소독필증 미리보기')
    expect(wrapper.get('[aria-label="소독필증 상세"]').text()).toContain('HSD-20261210-0284')
    // 같은 행을 다시 선택해도 선택이 취소되지 않습니다.
    await rows[0].trigger('keydown', { key: 'Enter' })
    expect(wrapper.get('[aria-label="소독필증 상세"]').text()).toContain('HSD-20261210-0284')
    // 유효·만료 배지는 두 역할 모두 숨기고 목록의 소독 상태에 따라 안내 문구를 변경합니다.
    const previewBadge = () => wrapper.find('.vehicle-visits__preview-heading .vehicle-register__badge')
    const notice = () => wrapper.get('.disinfection-certificate__notice')
    expect(previewBadge().exists()).toBe(false)
    expect(notice().text()).toBe('위 차량의 소독 완료 기록을 확인했습니다.')
    expect(rows[0].get('.vehicle-visits__status').text()).toBe('확인')
    expect(wrapper.findAll('.vehicle-visits__status svg')).toHaveLength(0)
    await rows[1].get('td').trigger('click')
    expect(wrapper.get('[aria-label="소독필증 상세"]').text()).toContain('HSD-20261210-0283')
    expect(rows[1].get('.vehicle-visits__status').text()).toBe('미확인')
    expect(previewBadge().exists()).toBe(false)
    expect(notice().text()).toBe('위 차량의 소독 상태를 확인이 필요합니다.')
    expect(notice().classes()).toContain('disinfection-certificate__notice--unconfirmed')
    wrapper.unmount()
  })

  it('시설·소독 조건을 적용하고 초기화, 정렬, 페이지 이동을 처리한다', async () => {
    const wrapper = await mountLogin()
    await wrapper.get('[autocomplete="username"]').setValue('admin001')
    await wrapper.get('[autocomplete="current-password"]').setValue('Admin123!')
    await wrapper.get('form').trigger('submit')
    await completeAccountSetup(wrapper)
    await button(wrapper, '차량 출입 이력 조회').trigger('click')
    expect(wrapper.get('h1').text()).toBe('차량 출입 이력 조회')
    expect(wrapper.get('[aria-label="차량 출입 현황"]').text()).toContain('금일 출입 기록')
    const table = () => wrapper.get('.vehicle-visits__table')
    expect(table().text()).toContain('83다 9012')
    await wrapper.get('[aria-label="마지막 페이지"]').trigger('click')
    expect(table().text()).toContain('이천 거점소독시설')
    await wrapper.get('[aria-label="첫 페이지"]').trigger('click')
    expect(table().text()).toContain('83다 9012')

    // 조건을 선택하는 동안 결과는 유지되고, 조회를 눌렀을 때 조건이 목록에 반영됩니다.
    const page = wrapper.get('.vehicle-visits')
    expect(page.text()).not.toContain('출입 구분')
    await page.findAll('select')[0].setValue('통제초소')
    await page.findAll('select')[2].setValue('unconfirmed')
    await page.get('form').trigger('submit')
    expect(page.get('#vehicle-visits-title').text()).toContain('총 3건')
    expect(table().text()).not.toContain('83다 9012')

    await button(wrapper, '초기화').trigger('click')
    expect(page.get('#vehicle-visits-title').text()).toContain('총 12건')
    await button(wrapper, '출입 일시').trigger('click')
    expect(table().get('.vehicle-visits__sort').attributes('aria-label')).toContain('오름차순')
    expect(table().findAll('tbody tr')[0].text()).toContain('완주 통제초소')
    wrapper.unmount()
  })
})

describe('관리자 차량 관리 메뉴', () => {
  // 삭제된 실시간 관제 대신 차량 관리 그룹의 출입 이력 바로 아래에서 이동 경로 조회를 엽니다.
  it('차량 관리에서 차량 이동 경로 조회를 열고 실시간 관제 메뉴는 표시하지 않는다', async () => {
    const wrapper = await mountLogin()
    await wrapper.get('[autocomplete="username"]').setValue('admin001')
    await wrapper.get('[autocomplete="current-password"]').setValue('Admin123!')
    await wrapper.get('form').trigger('submit')
    await completeAccountSetup(wrapper)
    const sidebar = wrapper.get('.ops-sidebar')
    const group = sidebar.findAll('.ops-sidebar__group').find((item) => item.get('.ops-sidebar__row').text() === '차량 관리')
    expect(group.findAll('.ops-sidebar__subrow').map((item) => item.text())).toEqual([
      '차량 등록 정보 조회', '차량 출입 이력 조회', '차량 이동 경로 조회',
    ])
    expect(sidebar.text()).not.toContain('GPS 이동 관제')
    expect(sidebar.text()).not.toContain('실시간 GPS 관제')
    await button(group, '차량 이동 경로 조회').trigger('click')
    expect(wrapper.get('h1').text()).toBe('차량 이동 경로 조회')
    expect(wrapper.find('.vehicle-tracks').exists()).toBe(true)
    wrapper.unmount()
  })
})

describe('거점 종합현황 차트', () => {
  it('집계 데이터를 바꾸면 도넛과 막대의 차트 데이터가 함께 바뀐다', async () => {
    const wrapper = mount(HubOverviewView, {
      props: { data: HUB_OVERVIEW },
      global: { stubs: { Echarts: chartStub } },
    })
    await vi.dynamicImportSettled()
    const donut = wrapper.get('.hub-processing__donut')
    const [donutChart, hourlyChart] = wrapper.findAllComponents(chartStub)

    // 서버 응답처럼 새 데이터를 넘기고 숫자와 차트 데이터가 함께 갱신되는지 확인합니다.
    await wrapper.setProps({
      data: {
        ...HUB_OVERVIEW,
        processing: HUB_OVERVIEW.processing.map((item, index) => ({
          ...item,
          count: index === 0 ? 80 : index === 1 ? 20 : 0,
        })),
        hourly: HUB_OVERVIEW.hourly.map((point, index) =>
          index === 0 ? { ...point, count: 42 } : point,
        ),
        recent: [...HUB_OVERVIEW.recent, ...HUB_OVERVIEW.recent],
        suspects: Array.from({ length: 8 }, () => HUB_OVERVIEW.suspects[0]),
      },
    })
    expect(donut.text()).toContain('이행률 80.0%')
    expect(donutChart.props('option').series[0].data.map(({ value }) => value)).toEqual([80, 20, 0])
    expect(hourlyChart.props('option').series[0].data[0]).toBe(42)
    // 서버가 더 많은 기록을 보내도 최근 소독 이력 다섯 건만 표시하고 오른쪽 카드는 비워 둡니다.
    expect(wrapper.findAll('.hub-table').map((table) => table.findAll('tbody tr').length)).toEqual([5])
    expect(wrapper.get('.hub-overview__placeholder').text()).toBe('')
    await wrapper.get('[aria-label="차량 출입 이력 조회"]').trigger('click')
    expect(wrapper.emitted('open-section')).toEqual([['차량 출입 이력 조회']])
    wrapper.unmount()
  })
})

describe('관리자 차량 이동 경로 조회', () => {
  it('차량과 기간에 따라 경로를 갱신하고 지도와 이벤트 선택을 공유한다', async () => {
    const wrapper = await mountLogin()
    await wrapper.get('[autocomplete="username"]').setValue('admin001')
    await wrapper.get('[autocomplete="current-password"]').setValue('Admin123!')
    await wrapper.get('form').trigger('submit')
    await completeAccountSetup(wrapper)
    await button(wrapper, '차량 이동 경로 조회').trigger('click')
    expect(wrapper.get('h1').text()).toBe('차량 이동 경로 조회')
    const view = wrapper.get('.vehicle-tracks')
    expect(view.text()).toContain('132.6')
    expect(view.text()).toContain('3시간 12분')
    expect(view.findAll('.vehicle-tracks__sequence').map((badge) => badge.text())).toEqual(['출발', '1', '2', '도착'])
    expect(view.get('[aria-label="지도 보령 통제초소"]').text()).toBe('1')
    expect(view.get('[aria-label="지도 논산 거점소독시설"]').text()).toBe('2')

    // 지도에서 출발 시설을 누르면 같은 차량 이벤트 행이 선택됩니다. 행의 어느 셀을 눌러도 선택을 해제할 수 있습니다.
    const marker = view.get('[aria-label="지도 홍성 거점소독시설"]')
    await marker.trigger('click')
    expect(tableRow(view, '홍성 거점소독시설').attributes('aria-selected')).toBe('true')
    await tableRow(view, '홍성 거점소독시설').findAll('td')[3].trigger('click')
    expect(marker.attributes('aria-pressed')).toBe('false')

    // 차량을 바꾸면 경로선, 거리, 방역 상태가 바뀌고 기간 밖에서는 빈 결과가 표시됩니다.
    const original = view.get('.kakao-map__canvas').attributes('data-path')
    const catalog = view.get('.vehicle-tracks__catalog')
    const vehicles = catalog.get('[aria-label="이동 경로 조회 차량 목록"]')
    expect(vehicles.get('thead').text()).toContain('등록 상태')
    expect(vehicles.get('thead').text()).not.toContain('등록지역')
    await vehicles.findAll('tbody tr')[1].trigger('click')
    expect(view.text()).toContain('74.2')
    expect(view.text()).toContain('일부 소독·출입 기록')
    expect(view.get('.kakao-map__canvas').attributes('data-path')).not.toBe(original)
    // 등록지역 열 제거 후에도 상단 조회 조건에서 지역과 기간을 선택해 조회할 수 있습니다.
    const filterForm = view.get('form.vehicle-tracks__filters-bar')
    await filterForm.get('select[aria-label="지역"]').setValue('경기도')
    await filterForm.trigger('submit')
    expect(view.find('.kakao-map__canvas').exists()).toBe(false)
    await filterForm.get('select[aria-label="지역"]').setValue('충청남도')
    await filterForm.trigger('submit')
    expect(view.find('.kakao-map__canvas').exists()).toBe(true)
    await filterForm.get('[aria-label="이동 시작 일시"]').setValue('2026-12-10T15:00')
    await filterForm.trigger('submit')
    expect(view.find('.kakao-map__canvas').exists()).toBe(false)
    expect(view.get('[role="status"]').text()).toContain('이동 경로가 없습니다')
    wrapper.unmount()
  })
})

describe('관리자 거점소독시설 현황', () => {
  it('지역·시설명 필터를 지도와 표에 함께 적용하고 시설 선택을 동기화한다', async () => {
    const wrapper = await mountLogin()
    await wrapper.get('[autocomplete="username"]').setValue('admin001')
    await wrapper.get('[autocomplete="current-password"]').setValue('Admin123!')
    await wrapper.get('form').trigger('submit')
    await completeAccountSetup(wrapper)
    await button(wrapper, '거점 소독시설 현황').trigger('click')
    expect(wrapper.get('h1').text()).toBe('거점소독시설 현황')
    const view = wrapper.get('.facility-overview')
    expect(view.get('.facility-overview__summary').text()).toContain('97.0%')

    // 지역이나 시설명을 입력하고 조회하면 표와 지도에 같은 시설만 표시됩니다.
    await view.get('[aria-label="시설 지역"]').setValue('충청남도')
    await view.get('form').trigger('submit')
    expect(view.findAll('.kakao-map__marker')).toHaveLength(5)
    await view.get('[aria-label="시설명 검색"]').setValue('보령')
    await view.get('form').trigger('submit')
    expect(view.get('#facility-results-title').text()).toContain('전체 1건')
    expect(view.findAll('.kakao-map__marker')).toHaveLength(1)

    // 지도에서 선택한 시설은 표의 동일한 행에서도 선택 상태가 되고, 고정 헤더와 분리된 본문 스크롤 영역에서 해당 행으로 이동합니다.
    const bodyWrap = view.get('.facility-overview__table .el-scrollbar__wrap').element
    const targetRow = view.get('.facility-overview__table tbody tr').element
    vi.spyOn(bodyWrap, 'getBoundingClientRect').mockReturnValue({ top: 138, height: 262 })
    Object.defineProperty(bodyWrap, 'clientHeight', { value: 262, configurable: true })
    vi.spyOn(targetRow, 'getBoundingClientRect').mockReturnValue({ top: 480, height: 48 })
    Object.defineProperty(targetRow, 'clientHeight', { value: 48, configurable: true })
    const marker = view.get('[aria-label="지도 보령 거점소독시설"]')
    await marker.trigger('click')
    expect(bodyWrap.scrollTop).toBe(342)
    expect(view.get('.facility-overview__table tbody tr').attributes('aria-selected')).toBe('true')
    expect(view.get('.facility-overview__selected').text()).toContain('156건')
    const level = Number(view.get('.kakao-map__canvas').attributes('data-level'))
    const fit = view.get('[title="지도 화면 맞춤"]')
    expect(fit.text()).toBe('100%')
    await view.get('[aria-label="지도 확대"]').trigger('click')
    expect(Number(view.get('.kakao-map__canvas').attributes('data-level'))).toBe(level - 1)
    expect(fit.text()).toBe('200%')
    await fit.trigger('click')
    expect(Number(view.get('.kakao-map__canvas').attributes('data-level'))).toBe(level)
    expect(fit.text()).toBe('100%')
    await view.get('[aria-label="지도 축소"]').trigger('click')
    expect(fit.text()).toBe('50%')
    await view.get('[aria-label="시설명 검색"]').setValue('일치하지 않음')
    await view.get('form').trigger('submit')
    expect(view.findAll('.kakao-map__marker')).toHaveLength(0)
    expect(view.text()).toContain('검색 조건에 맞는 시설이 없습니다.')
    wrapper.unmount()
  })
})

describe('관리자 통제초소 현황', () => {
  it('초소 전용 집계와 목록을 표시하고 지역·검색·지도 선택을 연결한다', async () => {
    const wrapper = await mountLogin()
    await wrapper.get('[autocomplete="username"]').setValue('admin001')
    await wrapper.get('[autocomplete="current-password"]').setValue('Admin123!')
    await wrapper.get('form').trigger('submit')
    await completeAccountSetup(wrapper)
    await button(wrapper, '통제초소 현황').trigger('click')
    expect(wrapper.get('h1').text()).toBe('통제초소 현황')
    const view = wrapper.get('.facility-overview--checkpoint')
    expect(view.get('.facility-overview__summary').text()).toContain('5,738')
    expect(view.get('table').text()).toContain('통과 차량 수')

    // 공통 시설 컴포넌트를 쓰더라도 초소 데이터와 검색 결과만 지도와 표에 표시됩니다.
    await view.get('[aria-label="시설 지역"]').setValue('충청남도')
    await view.get('form').trigger('submit')
    expect(view.findAll('.kakao-map__marker')).toHaveLength(5)
    await view.get('[aria-label="초소명 검색"]').setValue('예산')
    await view.get('form').trigger('submit')
    expect(view.get('#facility-results-title').text()).toContain('전체 1건')
    await view.get('[aria-label="지도 예산 통제초소"]').trigger('click')
    expect(tableRow(view, '예산 통제초소').attributes('aria-selected')).toBe('true')
    expect(view.get('.facility-overview__selected').text()).toContain('125대')
    wrapper.unmount()
  })
})

describe('관리자 방역 미이행 탐지', () => {
  it('탐지 집계를 보여 주고 선택한 차량과 페이지에 따라 상세를 바꾼다', async () => {
    const wrapper = await mountLogin()
    await wrapper.get('[autocomplete="username"]').setValue('admin001')
    await wrapper.get('[autocomplete="current-password"]').setValue('Admin123!')
    await wrapper.get('form').trigger('submit')
    await completeAccountSetup(wrapper)
    // 그룹 제목은 고정되고 하위 메뉴가 항상 표시됩니다. 탐지는 독립 메뉴에서 엽니다.
    const sidebar = wrapper.get('aside')
    expect(sidebar.find('[aria-expanded]').exists()).toBe(false)
    expect(sidebar.findAll('.ops-sidebar__subrow').map((item) => item.text())).not.toContain('실시간 GPS 관제')
    const detectionsMenu = button(sidebar, '방역 미이행 탐지')
    expect(detectionsMenu.classes()).toContain('ops-sidebar__row')
    await detectionsMenu.trigger('click')
    expect(wrapper.get('h1').text()).toBe('방역 미이행 탐지')
    const view = wrapper.get('.admin-violations')
    const detail = () => view.get('.violation-detail')
    expect(view.get('#violation-results-title').text()).toContain('전체 27건')
    await vi.dynamicImportSettled()
    const detectionChart = view.getComponent(chartStub).props('option')
    expect(detectionChart.yAxis.data).toEqual(['소독 기록 없음', '미등록 차량', '진입 거절 차량'])
    expect(detectionChart.series[0].data[0]).toBe(13)
    expect(detectionChart.series[0].emphasis).toEqual({ disabled: true })
    // 상세에는 중복 소독 기록 행을 표시하지 않고 두 탐지 유형을 위험 상태로 강조합니다.
    expect(detail().findAll('dt').map((label) => label.text())).toEqual(['차량번호', '탐지 유형', '시설명'])
    expect(detail().get('.violation-detail__danger').text()).toBe('소독 기록 없음')
    expect(view.get('thead').text()).toContain('탐지 일시')
    // 시각만 저장된 시연 데이터의 모든 행에 발생일을 함께 표시합니다.
    expect(view.findAll('tbody time').map((item) => item.text())).toEqual([
      '2026.12.10 14:26', '2026.12.10 13:50', '2026.12.10 11:12', '2026.12.10 10:05',
      '2026.12.10 09:59', '2026.12.10 09:53', '2026.12.10 09:47',
    ])
    await tableRow(view, '91나 5678').trigger('click')
    expect(detail().get('.violation-detail__danger').text()).toBe('미등록 차량')

    // 선택한 차량의 유형과 출입 기록이 상세에 반영되고, 다음 페이지는 첫 항목을 표시합니다.
    await tableRow(view, '92바 3456').trigger('click')
    expect(detail().text()).toContain('소독 기록 없음')
    expect(detail().text()).toContain('축산관계시설 진입')
    await button(view, '2').trigger('click')
    expect(view.get('[aria-current="page"]').text()).toBe('2')
    expect(view.find('[aria-label="이전 페이지"]').exists()).toBe(false)
    expect(view.find('[aria-label="다음 페이지"]').exists()).toBe(false)
    expect(view.find('[aria-label="첫 페이지"]').exists()).toBe(true)
    expect(view.find('[aria-label="마지막 페이지"]').exists()).toBe(true)
    expect(view.get('tbody tr').text()).toContain('24가 6004')
    expect(detail().text()).toContain('24가 6004')
    // 차량번호 검색과 탐지 일자 기준 이동 경로 연결을 확인합니다.
    await view.get('[aria-label="탐지 차량번호 검색"]').setValue('92바3456')
    await view.get('form').trigger('submit')
    expect(view.get('#violation-results-title').text()).toContain('전체 1건')
    // 경로 조회는 상세 제목과 같은 헤더에서 실행합니다.
    expect(view.get('section[aria-labelledby="violation-detail-title"] header button').text()).toBe('차량 이동 경로 조회')
    await button(view, '차량 이동 경로 조회').trigger('click')
    expect(wrapper.get('h1').text()).toBe('차량 이동 경로 조회')
    expect(wrapper.get('[aria-label="차량번호 검색"]').element.value).toBe('92바 3456')
    expect(wrapper.get('[aria-label="이동 시작 일시"]').element.value).toBe('2026-12-10T00:00')
    expect(wrapper.get('[aria-label="이동 종료 일시"]').element.value).toBe('2026-12-10T23:59')
    expect(wrapper.get('.vehicle-tracks__map-card').text()).toContain('92바 3456')
    wrapper.unmount()
  })
})

describe('관리자 방역통계', () => {
  it('기간과 지역을 바꾸면 집계, 차트, 지역 표를 함께 갱신한다', async () => {
    const wrapper = await mountLogin()
    await wrapper.get('[autocomplete="username"]').setValue('admin001')
    await wrapper.get('[autocomplete="current-password"]').setValue('Admin123!')
    await wrapper.get('form').trigger('submit')
    await completeAccountSetup(wrapper)
    expect(wrapper.get('.ops-sidebar').text()).not.toContain('통계관리')
    expect(button(wrapper, '방역통계').classes()).toContain('ops-sidebar__row')
    await button(wrapper, '사용자 관리').trigger('click')
    expect(wrapper.get('h1').text()).toBe('사용자 관리')
    await button(wrapper, '방역통계').trigger('click')
    await vi.dynamicImportSettled()
    expect(wrapper.get('h1').text()).toBe('방역통계')
    const view = wrapper.get('.biosecurity-stats')
    expect(view.get('.biosecurity-stats__kpis').text()).toContain('502,186')
    expect(view.get('.biosecurity-stats__donut').text()).toContain('98.2%')
    const [bars, donut, line] = view.findAllComponents(chartStub)
    expect(bars.props('option').xAxis.data).toHaveLength(12)
    expect(bars.props('option').series.every((item) => item.emphasis?.disabled)).toBe(true)
    expect(donut.props('option').series[0].type).toBe('pie')
    expect(donut.props('option').series[0].emphasis).toEqual({ disabled: true })
    expect(line.props('option').xAxis.data).toHaveLength(12)
    expect(line.props('option').series[0].emphasis).toEqual({ disabled: true })

    // 일별로 바꾸면 두 차트의 축과 최신 집계가 함께 갱신됩니다.
    await button(view, '일별').trigger('click')
    expect(view.get('.biosecurity-stats__kpis').text()).toContain('18,421')
    expect(bars.props('option').xAxis.data).toHaveLength(7)
    expect(bars.props('option').series.map((item) => item.label.distance)).toEqual([5, 5])
    expect(line.props('option').xAxis.data).toHaveLength(7)
    expect(line.props('option').yAxis.interval).toBe(1)
    await view.get('[aria-label="통계 시·도"]').setValue('충청남도')
    expect(view.get('.biosecurity-stats__kpis').text()).not.toContain('18,421')
    expect(view.findAll('tbody tr')).toHaveLength(1)
    expect(view.get('tbody').text()).toContain('충청남도')
    expect(bars.props('option').series[0].data.at(-1)).toBeLessThan(18_421)
    await view.get('[aria-label="전체 시·도로 초기화"]').trigger('click')
    expect(view.findAll('tbody tr')).toHaveLength(17)
    wrapper.unmount()
  })
})

describe('관리자 계정 실제 API 모드', () => {
  afterEach(() => {
    sessionStorage.clear()
    vi.restoreAllMocks()
    vi.unstubAllEnvs()
  })

  it('사용자 목록을 서버에서 읽고 시설 ID로 추가 및 권한 변경을 요청한다', async () => {
    sessionStorage.setItem('mseok.browser-tab.admin', '12345678-1234-4234-a234-123456789abc')
    sessionStorage.setItem('mseok.console.menu', '사용자 관리')
    const actor = { id: 'test-admin', userId: 1, name: '통합 테스트', phone: '01000000001', role: 'CONTROL_ADMIN' }
    const created = { userId: 2, loginId: 'test-hub', userName: '거점 테스트', phone: '01000000002',
      role: 'HUB_ADMIN', facilityId: 10, facilityName: '테스트 거점', organizationName: '테스트 거점' }
    vi.spyOn(adminSession, 'restoreAdminLogin').mockResolvedValue(actor)
    const users = [{ userId: 1, loginId: actor.id, userName: actor.name, phone: actor.phone, role: actor.role }]
    const get = vi.spyOn(browserSession.api, 'get').mockImplementation(async (path) => {
      if (path === '/admin/users') return { code: 'SUCCESS', data: { items: [...users], pageInfo: { totalPages: 1 } } }
      if (path === '/admin/users/hubs') return { code: 'SUCCESS', data: [{ facilityId: 10, facilityName: '테스트 거점' }] }
      return { code: 'SUCCESS', data: { items: [], unreadCount: 0 } }
    })
    const post = vi.spyOn(browserSession.api, 'post').mockImplementation(async () => {
      users.push(created)
      return { data: created }
    })
    const patch = vi.spyOn(browserSession.api, 'patch').mockImplementation(async () => {
      users[1] = { ...created, role: 'CONTROL_ADMIN', facilityId: null }
      return { data: users[1] }
    })
    const wrapper = await mountLogin('/', { mode: 'api', stubs: { AdminOverviewView: true } })
    await flushPromises()
    const view = wrapper.get('.admin-user-management')
    expect(get).toHaveBeenCalledWith('/admin/users', expect.objectContaining({ params: { page: 0, size: 100 } }))
    expect(tableRow(view, 'test-admin').text()).toContain('현재 계정')
    await button(view, '사용자 추가').trigger('click')
    await flushPromises()
    const form = wrapper.get('.admin-user-management form.admin-account-setup')
    const [id, name, phone, organization, password, confirmation] = form.findAll('input')
    await id.setValue('test-hub')
    await name.setValue('거점 테스트')
    await phone.setValue('01000000002')
    await password.setValue('test-password')
    await confirmation.setValue('test-password')
    await form.get('select').setValue('HUB_ADMIN')
    await organization.setValue('테스트 거점')
    await form.trigger('submit')
    await flushPromises()
    expect(post).toHaveBeenCalledWith('/admin/users', expect.objectContaining({ facilityId: 10, role: 'HUB_ADMIN' }))
    const row = tableRow(view, 'test-hub')
    expect(row.text()).toContain('테스트 거점')
    await button(row, '권한 변경').trigger('click')
    await flushPromises()
    const roleForm = wrapper.get('.admin-user-management form.admin-account-setup')
    await roleForm.get('select').setValue('CONTROL_ADMIN')
    await roleForm.trigger('submit')
    await flushPromises()
    expect(patch).toHaveBeenCalledWith('/admin/users/2/role', { role: 'CONTROL_ADMIN', facilityId: null })
    expect(tableRow(view, 'test-hub').text()).toContain('관리자')
    wrapper.unmount()
  })

  it('내 정보 저장과 현재 비밀번호 확인을 실제 API에 요청하고 오류 후 재시도한다', async () => {
    sessionStorage.setItem('mseok.browser-tab.admin', '12345678-1234-4234-a234-123456789abc')
    sessionStorage.setItem('mseok.console.menu', '마이페이지')
    const actor = { id: 'test-admin', userId: 1, name: '테스트 관리자', phone: '01000000001', role: 'CONTROL_ADMIN' }
    vi.spyOn(adminSession, 'restoreAdminLogin').mockResolvedValue(actor)
    vi.spyOn(browserSession.api, 'get').mockResolvedValue({ code: 'SUCCESS', data: { items: [], unreadCount: 0 } })
    const patch = vi.spyOn(browserSession.api, 'patch').mockResolvedValue({
      data: { userId: 1, loginId: actor.id, userName: '수정 관리자', phone: '01000000002', role: actor.role },
    })
    const post = vi.spyOn(browserSession.api, 'post').mockRejectedValueOnce({
      response: { status: 400, data: { detail: '현재 비밀번호가 올바르지 않습니다.' } },
    }).mockResolvedValue(undefined)
    vi.spyOn(browserSession, 'logout').mockResolvedValue(undefined)
    const wrapper = await mountLogin('/', { mode: 'api', stubs: { AdminOverviewView: true } })
    await flushPromises()
    const page = wrapper.get('.admin-profile')
    expect(page.text()).toContain('010-0000-0001')
    await button(page, '정보 수정').trigger('click')
    await page.get('[autocomplete="name"]').setValue('수정 관리자')
    await page.get('[autocomplete="tel-national"]').setValue('01000000002')
    await page.get('form').trigger('submit')
    await flushPromises()
    expect(patch).toHaveBeenCalledWith('/auth/me', { userName: '수정 관리자', phone: '01000000002' })
    expect(wrapper.get('.ops-header__profile').text()).toContain('수정 관리자')
    await button(page, '비밀번호 변경').trigger('click')
    const form = wrapper.get('.admin-profile--password form')
    await form.get('[autocomplete="current-password"]').setValue('wrong-password')
    for (const input of form.findAll('[autocomplete="new-password"]')) await input.setValue('test-new-password')
    await form.trigger('submit')
    await flushPromises()
    expect(form.text()).toContain('현재 비밀번호가 올바르지 않습니다')
    await form.get('[autocomplete="current-password"]').setValue('test-password')
    await form.trigger('submit')
    await flushPromises()
    expect(post).toHaveBeenLastCalledWith('/auth/me/password', {
      currentPassword: 'test-password', newPassword: 'test-new-password',
    })
    expect(wrapper.get('h1').text()).toBe('로그인')
    wrapper.unmount()
  })
})

describe('관리자 사용자 관리', () => {
  // 사용자를 추가한 뒤 권한을 변경하고, 생성된 계정으로 실제 시연 로그인을 확인합니다.
  it('관리자가 사용자 계정을 추가하고 관리 권한을 변경한다', async () => {
    const wrapper = await mountLogin()
    await wrapper.get('[autocomplete="username"]').setValue('admin001')
    await wrapper.get('[autocomplete="current-password"]').setValue('Admin123!')
    await wrapper.get('form').trigger('submit')
    await completeAccountSetup(wrapper)
    await button(wrapper, '사용자 관리').trigger('click')
    const view = wrapper.get('.admin-user-management')
    expect(view.get('#admin-users-title').text()).toContain('전체 2명')
    const filters = view.get('[aria-label="사용자 조회조건"]')
    await filters.get('[aria-label="관리 권한 조회"]').setValue('HUB_ADMIN')
    await filters.trigger('submit')
    expect(view.get('#admin-users-title').text()).toContain('조회 1명')
    expect(tableRow(view, 'hub001')).toBeDefined()
    expect(tableRow(view, 'admin001')).toBeUndefined()
    await button(filters, '초기화').trigger('click')
    await filters.get('[aria-label="검색 항목"]').setValue('id')
    await filters.get('[aria-label="사용자 검색"]').setValue('admin001')
    await filters.trigger('submit')
    expect(tableRow(view, 'admin001')).toBeDefined()
    expect(tableRow(view, 'hub001')).toBeUndefined()
    await button(filters, '초기화').trigger('click')
    expect(view.get('#admin-users-title').text()).toContain('조회 2명')
    await button(view, '사용자 추가').trigger('click')
    await flushPromises()
    const form = wrapper.get('.admin-user-management form.admin-account-setup')
    const fields = form.findAll('input')
    await fields[0].setValue('test-user')
    await fields[1].setValue('합성 신규 사용자')
    await fields[2].setValue('01000000004')
    await fields[3].setValue('테스트 방역시설')
    await form.get('select').setValue('HUB_ADMIN')
    await fields[4].setValue('test-initial-password')
    await fields[5].setValue('test-initial-password')
    await form.trigger('submit')
    expect(view.get('#admin-users-title').text()).toContain('전체 3명')
    const row = tableRow(view, 'test-user')
    expect(row.text()).toContain('거점소독시설 관리자')
    await button(row, '권한 변경').trigger('click')
    await flushPromises()
    const roleForm = wrapper.get('.admin-user-management form.admin-account-setup')
    await roleForm.get('select').setValue('CONTROL_ADMIN')
    await roleForm.trigger('submit')
    expect(tableRow(view, 'test-user').text()).not.toContain('거점소독시설 관리자')
    await button(wrapper, '로그아웃').trigger('click')
    await flushPromises()
    await wrapper.get('[autocomplete="username"]').setValue('test-user')
    await wrapper.get('[autocomplete="current-password"]').setValue('test-initial-password')
    await wrapper.get('form').trigger('submit')
    expect(wrapper.get('h1').text()).toBe('종합현황')
    expect(wrapper.get('.ops-sidebar').text()).toContain('사용자 관리')
    wrapper.unmount()
  })
})

describe('거점소독시설 관리자 메뉴 구성', () => {
  it('차량 등록 정보 조회와 소독필증 발급·조회 메뉴를 표시하지 않는다', async () => {
    const wrapper = await mountLogin()
    await wrapper.get('[autocomplete="username"]').setValue('hub001')
    await wrapper.get('[autocomplete="current-password"]').setValue('Hub123!')
    await wrapper.get('form').trigger('submit')
    await completeAccountSetup(wrapper)
    const sidebarText = wrapper.get('aside').text()
    expect(sidebarText).not.toContain('차량 등록 정보 조회')
    expect(sidebarText).not.toContain('차량 등록 정보 확인')
    expect(sidebarText).not.toContain('차량 관리')
    expect(sidebarText).not.toContain('소독필증 관리')
    // 거점의 독립 발급 조회 메뉴는 제거하고 번호판 인식·필증 작성은 제공합니다.
    expect(sidebarText).not.toContain('소독필증 발급·조회')
    expect(sidebarText).not.toContain('방역 이력 관리')
    expect(sidebarText).not.toContain('사용자 관리')
    expect(sidebarText).not.toContain('방역 미이행 탐지')
    expect(wrapper.find('[aria-label="최근 방역 미이행 의심 차량 상세보기"]').exists()).toBe(false)
    // 기존 카드 외곽만 남기고 탐지 제목, 표, 출입 시각 표기를 제거합니다.
    expect(wrapper.find('[aria-label="최근 방역 미이행 의심 차량"]').exists()).toBe(false)
    expect(wrapper.get('.hub-overview__placeholder').text()).toBe('')
    expect(wrapper.get('[aria-label="최근 차량 소독 이력"]').text()).toContain('소독 일시')
    for (const label of [
      '차량 출입 이력 조회',
      '번호판 인식·필증 작성',
    ]) {
      expect(button(wrapper, label).classes()).toContain('ops-sidebar__row')
    }
    wrapper.unmount()
  })
})

describe('거점소독시설 관리자 차량 출입 이력 조회', () => {
  it('전국 집계 카드 없이 공통 조건으로 출입 이력을 조회한다', async () => {
    const wrapper = await mountLogin()
    await wrapper.get('[autocomplete="username"]').setValue('hub001')
    await wrapper.get('[autocomplete="current-password"]').setValue('Hub123!')
    await wrapper.get('form').trigger('submit')
    await completeAccountSetup(wrapper)
    await button(wrapper, '차량 출입 이력 조회').trigger('click')
    expect(wrapper.get('h1').text()).toBe('차량 출입 이력 조회')
    expect(wrapper.find('[aria-label="차량 출입 현황"]').exists()).toBe(false)

    // 거점 계정에서도 차량번호 검색과 초기화는 통합 관리자 화면과 같은 방식으로 동작합니다.
    const view = wrapper.get('.vehicle-visits')
    expect(view.text()).not.toContain('출입 구분')
    await view.get('input[placeholder^="차량번호를 입력하세요."]').setValue('83다9012')
    await view.get('form').trigger('submit')
    expect(view.get('#vehicle-visits-title').text()).toContain('총 1건')
    expect(view.get('tbody').text()).toContain('홍성 거점소독시설')
    // OCR 원본으로 검색하면 최종 번호와 다른 기록은 조회되지 않습니다.
    await view.get('input[placeholder^="차량번호를 입력하세요."]').setValue('83다9013')
    await view.get('form').trigger('submit')
    expect(view.get('#vehicle-visits-title').text()).toContain('총 0건')
    await button(view, '초기화').trigger('click')
    expect(view.get('#vehicle-visits-title').text()).toContain('총 12건')
    wrapper.unmount()
  })
})

describe('거점 번호판 인식·필증 작성', () => {
  it('카메라와 인식 결과·필증을 표시하고 상단 버튼으로 차량번호를 정정한다', async () => {
    const wrapper = await mountLogin('/', { attachTo: document.body })
    await wrapper.get('[autocomplete="username"]').setValue('hub001')
    await wrapper.get('[autocomplete="current-password"]').setValue('Hub123!')
    await wrapper.get('form').trigger('submit')
    await completeAccountSetup(wrapper)
    await button(wrapper, '번호판 인식·필증 작성').trigger('click')
    const view = wrapper.get('.hub-plate')
    expect(wrapper.get('h1').text()).toBe('번호판 인식·필증 작성')
    expect(view.get('.hub-plate__number').text()).toBe('83다 9012')
    // 공통 필증 항목에는 유효기간이 없고 차량번호 칸은 직접 수정하지 못합니다.
    const certificate = view.get('.hub-plate__paper')
    expect(certificate.findAll('th').map((cell) => cell.text())).toEqual(certificateLabels)
    // 작성 화면에서는 소독 완료 여부를 표에 표시하므로 하단 안내 박스는 숨깁니다.
    expect(certificate.find('.disinfection-certificate__notice').exists()).toBe(false)
    expect(certificate.text()).toContain('소독 완료 여부진행중')
    // 작성 카드 상단의 발급 상태도 같은 발급 결과에 맞춰 바뀝니다.
    const status = view.get('.hub-plate__certificate-actions [role="status"]')
    expect(status.text()).toBe('미발급')
    expect(status.classes()).toContain('hub-plate__badge--danger')
    expect(certificate.text()).toContain('테스트 거점소독시설')
    // 등록 차량의 성명·연락처·차량 용도는 조회값을 표시합니다.
    expect(certificate.find('[aria-label="성명"]').exists()).toBe(false)
    expect(certificate.find('[aria-label="연락처"]').exists()).toBe(false)
    expect(certificate.find('[aria-label="차량 용도"]').exists()).toBe(false)
    // 출발지는 소속 시설로 고정하고 도착지에 입력한 값을 필증으로 발급합니다.
    expect(view.get('[aria-label="차량 이동 경로"]').text()).toContain('테스트 거점소독시설')
    expect(view.get('[aria-label="도착지"]').element.value).toBe('')
    expect(certificate.find('input[aria-label="차량번호 수동 입력"]').exists()).toBe(false)

    // 기타 오른쪽 입력칸은 항상 표시하되 기타를 선택했을 때만 입력할 수 있습니다.
    const otherInput = view.get('[aria-label="기타 소독지역"]')
    expect(otherInput.attributes()).toHaveProperty('disabled')
    await view.get('input[type="checkbox"][value="위험지역"]').setValue(true)
    await view.get('input[type="checkbox"][value="기타"]').setValue(true)
    expect(otherInput.attributes()).not.toHaveProperty('disabled')
    await otherInput.setValue('예산군')
    expect(otherInput.element.value).toBe('예산군')
    await view.get('input[type="checkbox"][value="기타"]').setValue(false)
    expect(otherInput.attributes()).toHaveProperty('disabled')

    // 번호판 인식 결과 상단의 차량번호 정정 버튼으로 번호판을 바꾸면 결과와 필증이 함께 바뀝니다.
    await button(view, '차량번호 정정').trigger('click')
    await view.get('[aria-label="차량번호 정정 입력"]').setValue('00가 0000')
    await view.get('#plate-correction-form').trigger('submit')
    expect(view.get('.hub-plate__number').text()).toBe('00가 0000')
    expect(certificate.text()).toContain('00가 0000')
    expect(view.get('.hub-plate__result-meta').text()).toContain('미등록')
    const admission = view.get('.hub-plate__admission')
    // 상단 상태 배지 옆의 승인 버튼은 입력 양식과 연결되어 있습니다.
    expect(admission.get('.hub-plate__admission-controls [role="status"]').text()).toBe('판정 대기')
    expect(button(admission.get('.hub-plate__admission-controls'), '승인').attributes('form')).toBe('plate-admission-form')
    const issue = button(view.get('.hub-plate__certificate'), '발급')
    expect(view.find('.hub-plate__save').exists()).toBe(false)
    expect(button(view.get('.hub-plate__certificate'), '저장')).toBeUndefined()
    expect(issue.attributes()).toHaveProperty('disabled')
    expect(view.get('[aria-label="성명"]').attributes()).toHaveProperty('disabled')
    expect(view.get('[aria-label="기타 소독지역"]').attributes()).toHaveProperty('disabled')
    await admission.get('form').trigger('submit')
    expect(admission.text()).toContain('출입 사유를 입력해 주세요.')
    // 출입 판정은 사유만 입력하며 도착지는 승인 전까지 수정할 수 없습니다.
    expect(admission.findAll('label').map((label) => label.text())).toEqual(['출입 사유 *'])
    expect(view.get('[aria-label="도착지"]').attributes()).toHaveProperty('disabled')
    await admission.get('[aria-label="출입 사유"]').setValue('시연용 확인 사유')
    await button(admission, '거부').trigger('click')
    await button(wrapper, '취소').trigger('click')
    expect(admission.text()).toContain('판정 대기')
    await button(admission, '거부').trigger('click')
    await button(wrapper.get('.app-confirm-dialog'), '거부').trigger('click')
    await flushPromises()
    expect(admission.get('[role="status"]').text()).toBe('출입 거부')
    expect(issue.attributes()).toHaveProperty('disabled')
    expect(button(admission, '승인').attributes()).toHaveProperty('disabled')
    expect(button(admission, '거부').attributes()).toHaveProperty('disabled')
    expect(view.get('[aria-label="도착지"]').element.value).toBe('')
    // 다른 미등록 번호로 정정하면 판정 대기 상태로 초기화되어 출입 승인 후 필증을 발급할 수 있습니다.
    await button(view, '차량번호 정정').trigger('click')
    await view.get('[aria-label="차량번호 정정 입력"]').setValue('00가 0001')
    await view.get('#plate-correction-form').trigger('submit')
    await admission.get('[aria-label="출입 사유"]').setValue('시연용 확인 사유')
    await admission.get('form').trigger('submit')
    await button(wrapper.get('.app-confirm-dialog'), '승인').trigger('click')
    await flushPromises()
    expect(admission.get('[role="status"]').text()).toBe('출입 승인')
    expect(issue.attributes()).not.toHaveProperty('disabled')
    await issue.trigger('click')
    expect(view.get('[aria-label="성명"]').element.validity.valueMissing).toBe(true)
    expect(view.find('.hub-plate__certificate .inline-feedback').exists()).toBe(false)
    expect(button(wrapper, '완료 확인 및 발급')).toBeUndefined()
    // 성공한 승인 정보는 입력란과 판정 버튼에서 다시 변경할 수 없습니다.
    expect(admission.get('[aria-label="출입 사유"]').attributes()).toHaveProperty('disabled')
    expect(button(admission, '승인').attributes()).toHaveProperty('disabled')
    expect(button(admission, '거부').attributes()).toHaveProperty('disabled')
    // 승인 후에도 안내 문구를 유지하고 도착지는 소독필증에서 직접 작성합니다.
    expect(admission.text()).toContain('출입 승인 후 소독필증을 작성하고 발급할 수 있습니다.')
    const destinationInput = view.get('[aria-label="도착지"]')
    expect(destinationInput.element.value).toBe('')
    expect(destinationInput.attributes()).not.toHaveProperty('disabled')
    await destinationInput.setValue('시연용 목적지')
    // 출입 승인된 미등록 차량의 수동 입력값은 저장과 발급에 반영됩니다.
    await view.get('[aria-label="성명"]').setValue('합성 운전자')
    // 하이픈 없이 입력해도 필증의 연락처는 정해진 전화번호 양식으로 저장합니다.
    await view.get('[aria-label="연락처"]').setValue('01000000000')
    expect(view.get('[aria-label="연락처"]').element.value).toBe('010-0000-0000')
    expect(view.find('[aria-label="차량 용도"]').exists()).toBe(false)
    expect(certificate.text()).toContain('차량 용도—')
    // 소독내용은 네 개 중 원하는 항목을 동시에 선택하고 발급 뒤에는 텍스트로 확인합니다.
    const treatments = view.get('[aria-label="소독내용"]')
    expect(treatments.findAll('input[type="checkbox"]').map((item) => item.element.value)).toEqual(['차량 내부 소독', '차량 외부 소독', '운전자 소독', '기타 소독'])
    // 기본값은 외부 소독과 운전자 소독이며 내부 소독은 직접 선택합니다.
    expect(treatments.findAll('input:checked').map((item) => item.element.value)).toEqual(['차량 외부 소독', '운전자 소독'])
    await treatments.get('input[value="차량 내부 소독"]').setValue(true)
    const otherTreatment = treatments.get('[aria-label="기타 소독 내용"]')
    expect(otherTreatment.attributes()).toHaveProperty('disabled')
    await treatments.get('input[value="기타 소독"]').setValue(true)
    expect(otherTreatment.attributes()).not.toHaveProperty('disabled')
    await otherTreatment.setValue('바퀴 소독')
    expect(status.text()).toBe('미발급')
    // 소독지역을 하나 이상 골라야 발급할 수 있으며 첫 항목을 반드시 고를 필요는 없습니다.
    const regions = view.get('[aria-label="소독지역"]')
    expect(regions.get('input[value="발생지"]').element.validity.valueMissing).toBe(true)
    await button(view.get('.hub-plate__certificate'), '발급').trigger('click')
    expect(button(wrapper, '완료 확인 및 발급')).toBeUndefined()
    await regions.get('input[value="위험지역"]').setValue(true)
    expect(regions.get('input[value="발생지"]').element.validity.valueMissing).toBe(false)
    // 발급한 뒤에만 작성본과 이력에 번호가 표시되고 출력 버튼이 활성화됩니다.
    await button(view.get('.hub-plate__certificate'), '발급').trigger('click')
    await button(wrapper, '완료 확인 및 발급').trigger('click')
    await flushPromises()
    expect(certificate.text()).toContain('소독 완료 여부완료')
    expect(status.text()).toBe('유효')
    expect(certificate.text()).toContain('HSD-20261210-0284')
    expect(certificate.text()).toContain('차량 내부 소독, 차량 외부 소독, 운전자 소독, 기타 소독 (바퀴 소독)')
    expect(certificate.text()).toContain('합성 운전자')
    expect(certificate.text()).toContain('010-0000-0000')
    expect(certificate.text()).toContain('차량 용도—')
    expect(certificate.text()).toContain('테스트 거점소독시설 → 시연용 목적지')
    expect(view.find('[aria-label="도착지"]').exists()).toBe(false)
    expect(view.find('[aria-label="소독내용"]').exists()).toBe(false)
    expect(view.get('.hub-plate__print').attributes()).not.toHaveProperty('disabled')

    await view.get('[aria-label="영상 크게 보기"]').trigger('click')
    expect(view.get('.hub-plate__camera').classes()).toContain('hub-plate__camera--expanded')
    await view.get('[aria-label="영상 크게 보기 닫기"]').trigger('click')
    expect(view.get('.hub-plate__camera').classes()).not.toContain('hub-plate__camera--expanded')
    // 시연에서도 연결된 출입 이력을 정정한 번호로 조회합니다.
    await button(wrapper, '차량 출입 이력 조회').trigger('click')
    const visits = wrapper.get('.vehicle-visits')
    await visits.get('input[placeholder^="차량번호를 입력하세요."]').setValue('00가0001')
    await visits.get('form').trigger('submit')
    expect(visits.get('#vehicle-visits-title').text()).toContain('총 1건')
    expect(visits.get('tbody').text()).toContain('00가 0001')
    sessionStorage.removeItem(DEMO_PLATE_CORRECTION_KEY)
    sessionStorage.removeItem(DEMO_ADMISSION_KEY)
    wrapper.unmount()
  })
})

describe('보존된 거점소독시설 관리자 방역 미이행 탐지', () => {
  // 활성 메뉴와 별도로 향후 농가 관리자에서 재사용할 화면의 기존 동작을 확인합니다.
  it('차량 이력을 확인하고 선택한 차량에 조치를 기록한다', async () => {
    vi.stubEnv('VITE_API_MODE', 'demo')
    const wrapper = mount(HubDetectionsView, {
      props: { actor: '테스트 거점 관리자' },
      global: { stubs: { Echarts: chartStub } },
    })
    const view = wrapper.get('.hub-detections')
    expect(view.get('.hub-detections__identity').text()).toContain('83다 9012')
    // 일자별 차트에 당일 날짜와 탐지 건수가 전달되는지 확인합니다.
    await vi.dynamicImportSettled()
    const trendChart = view.getComponent(chartStub).props('option')
    expect(trendChart.xAxis.data.at(-1)).toBe('12/10')
    expect(trendChart.series[0].data.at(-1).value).toBe(3)

    // 차량 상세를 바꾸면 탐지 사유와 이전 출입 이력이 해당 차량의 값으로 바뀝니다.
    await view.get('[aria-label="45버 7789 탐지 상세"]').trigger('click')
    expect(view.get('.hub-detections__reason').text()).toContain('소독 시간이 기준에 미달')
    await button(view, '차량 이력 조회').trigger('click')
    expect(view.get('#hub-detection-visits').text()).toContain('홍성 거점소독시설 진입')
    await button(view, '조치 등록').trigger('click')
    const form = view.get('#hub-detection-action')
    await form.get('select').setValue('확인 완료')
    await form.get('input').setValue('재소독 기록 확인')
    await form.trigger('submit')
    expect(view.get('.hub-detections__actions-log').text()).toContain('재소독 기록 확인')
    expect(view.get('.hub-detections__identity').text()).toContain('조치 완료')
    expect(view.get('[aria-label="거점 방역 탐지 집계"]').text()).toContain('282')
    wrapper.unmount()
  })
})
