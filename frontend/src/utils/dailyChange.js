const countFormat = new Intl.NumberFormat('ko-KR', { signDisplay: 'exceptZero' })
const rateFormat = new Intl.NumberFormat('ko-KR', {
  minimumFractionDigits: 1, maximumFractionDigits: 1, signDisplay: 'exceptZero',
})

// 증감률의 분모는 전일 집계입니다. 전일 집계가 0이면 대신 건수 증감만 표시합니다.
export function dailyChange(current, difference, unit) {
  if (!Number.isFinite(difference)) return '전일 대비 —'
  const previous = current - difference
  const arrow = difference > 0 ? '▲ ' : difference < 0 ? '▼ ' : ''
  const rate = previous > 0 ? ` (${rateFormat.format(difference / previous * 100)}%)` : ''
  return `${arrow}전일 대비 ${countFormat.format(difference)}${unit}${rate}`
}
