// API-18(GET /api/v1/admin/biosecurity-statistics) 연결 전 사용하는 통계 시연 자료입니다.
// 지역별 가중치는 전국 예시 수치를 5개 지역에 나누기 위한 합성 비율입니다.
export const BIOSECURITY_REGIONS = [
  { name: '경기', province: '경기도', ratio: 0.2557 },
  { name: '충남', province: '충청남도', ratio: 0.2473 },
  { name: '경북', province: '경상북도', ratio: 0.2014 },
  { name: '전북', province: '전북특별자치도', ratio: 0.1598 },
  { name: '전남', province: '전라남도', ratio: 0.1358 },
]

export const BIOSECURITY_PERIODS = [
  { id: 'daily', label: '일별' },
  { id: 'weekly', label: '주별' },
  { id: 'monthly', label: '월별' },
]

// 각 행은 기간 이름, 출입 수, 필증 수, 방역 판정 수, 이행률(%)입니다.
const samples = {
  daily: [
    ['12/04', 15842, 10428, 4104, 97.8],
    ['12/05', 16287, 10922, 4244, 98.0],
    ['12/06', 15903, 11102, 4043, 98.0],
    ['12/07', 16418, 11514, 4506, 98.1],
    ['12/08', 17265, 12050, 4726, 98.3],
    ['12/09', 17037, 12108, 4686, 98.3],
    ['12/10', 18421, 12683, 5050, 98.5],
  ],
  weekly: [
    ['10/26', 94694, 67254, 20300, 97.6],
    ['11/02', 102770, 73651, 21920, 97.8],
    ['11/09', 107145, 76828, 22450, 97.9],
    ['11/16', 109981, 80504, 23140, 98.0],
    ['11/23', 113869, 81639, 24671, 98.1],
    ['11/30', 115077, 83414, 25120, 98.2],
    ['12/07', 118806, 86522, 26792, 98.4],
  ],
  monthly: [
    // 두 월별 그래프가 연초부터 연말까지 표시하도록 1~5월도 합성 집계를 제공합니다.
    ['1월', 256432, 184250, 49210, 97.3],
    ['2월', 249715, 179580, 47862, 97.4],
    ['3월', 274286, 198640, 53140, 97.5],
    ['4월', 286730, 208195, 57648, 97.5],
    ['5월', 298164, 218406, 62750, 97.6],
    ['6월', 312390, 233102, 68120, 97.7],
    ['7월', 360214, 253891, 73105, 97.9],
    ['8월', 362551, 261348, 76804, 97.9],
    ['9월', 399822, 287013, 83374, 98.0],
    ['10월', 441456, 319889, 90328, 98.1],
    ['11월', 465729, 347121, 99762, 98.1],
    ['12월', 502186, 369284, 108857, 98.2],
  ],
}

// 앞 지역은 내림으로 분배하고, 마지막 지역에 나머지를 넣어 합계가 원본과 항상 맞게 합니다.
function splitCount(total, ratios = BIOSECURITY_REGIONS.map((region) => region.ratio)) {
  let remaining = total
  return ratios.map((ratio, index) => {
    if (index === ratios.length - 1) return remaining
    const value = Math.floor(total * ratio)
    remaining -= value
    return value
  })
}

// 건수만 나누어 저장합니다. 전체 이행률은 지역별 비율의 평균이 아닌, 전체 판정 건수로 계산합니다.
export const BIOSECURITY_STATS = Object.fromEntries(
  Object.entries(samples).map(([period, values]) => [
    period,
    values.map(([label, entries, certificates, decisions, rate]) => {
      const completed = Math.round((decisions * rate) / 100)
      const suspected = Math.round(decisions * 0.007)
      const [entryCounts, certificateCounts, completedCounts] = [
        entries,
        certificates,
        completed,
      ].map((count) => splitCount(count))
      // 확인 중과 미이행 의심의 분포를 다르게 두어 지역을 바꿀 때 이행률 차이도 확인할 수 있습니다.
      const pendingCounts = splitCount(
        decisions - completed - suspected,
        [0.28, 0.22, 0.24, 0.14, 0.12],
      )
      const suspectedCounts = splitCount(suspected, [0.22, 0.16, 0.35, 0.15, 0.12])
      return {
        label,
        // 표에는 약칭을 쓰고 시·도 필터는 공식 명칭으로 비교합니다.
        regions: BIOSECURITY_REGIONS.map(({ name, province }, index) => ({
          name,
          province,
          entries: entryCounts[index],
          certificates: certificateCounts[index],
          completed: completedCounts[index],
          pending: pendingCounts[index],
          suspected: suspectedCounts[index],
        })),
      }
    }),
  ]),
)
