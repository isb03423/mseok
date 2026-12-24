import { createRouter, createWebHistory } from 'vue-router';

const router = createRouter({
  // 브라우저 주소와 뒤로·앞으로 이동을 라우터에 연결합니다. BASE_URL은 배포 경로를 따릅니다.
  history: createWebHistory(import.meta.env.BASE_URL),
  // path는 기본 주소, alias는 같은 화면을 여는 별도 주소입니다.
  routes: [
    {
      path: '/driver',
      alias: '/driver/login',
      name: 'driver-login',
      meta: { title: '운전자 로그인' },
      // 이 주소가 처음 열릴 때 해당 화면 코드를 불러옵니다.
      component: () => import('../views/DriverLoginView.vue'),
    },
    {
      path: '/livestock',
      name: 'livestock-facility',
      meta: { title: '축산관계시설 관리자' },
      component: () => import('../views/LivestockFacilityView.vue'),
    },
    {
      path: '/',
      name: 'admin-login',
      meta: { title: '관리자 로그인' },
      // 로그인과 계정 복구는 기본 주소에서 화면 상태에 따라 전환합니다.
      component: () => import('../views/AdminLoginView.vue'),
    },
    // 정의되지 않은 경로로 진입하면 빈 화면 대신 기본 로그인 경로로 안내합니다.
    {
      path: '/:pathMatch(.*)*',
      redirect: '/',
    },
  ],
})

// 주소 이동이 성공하면 현재 화면의 제목을 브라우저 탭 제목에 반영합니다.
router.afterEach((to, _from, failure) => {
  if (failure) return;
  if (typeof to.meta.title === 'string') {
    document.title = to.meta.title;
  }
});

export default router;
