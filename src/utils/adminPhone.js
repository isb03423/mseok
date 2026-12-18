// 관리자 계정 입력 화면에서는 숫자를 3-4-4자리로 표시합니다.
export function formatAdminPhone(value) {
  const digits = String(value ?? '').replace(/\D/g, '').slice(0, 11)
  return [digits.slice(0, 3), digits.slice(3, 7), digits.slice(7)].filter(Boolean).join('-')
}

// 중간 숫자를 수정하거나 붙여 넣어도 입력값과 커서가 같은 위치를 유지합니다.
export function updateAdminPhoneInput(event) {
  const input = event.target
  const formatted = formatAdminPhone(input.value)
  const digitsBeforeCursor = Math.min(
    formatted.replaceAll('-', '').length,
    input.value.slice(0, input.selectionStart).replace(/\D/g, '').length,
  )
  if (input.value !== formatted) {
    const cursor = digitsBeforeCursor + Number(digitsBeforeCursor > 3) + Number(digitsBeforeCursor > 7)
    input.value = formatted
    input.setSelectionRange(cursor, cursor)
  }
  return formatted
}
