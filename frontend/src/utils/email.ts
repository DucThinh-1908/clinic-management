// Quy tắc phải khớp với AccountEmailValidator.java ở backend
const EMAIL_PATTERN = /^[a-z0-9_%+-]+(\.[a-z0-9_%+-]+)*@([a-z0-9-]+\.)+[a-z]{2,}$/

const editDistance = (a: string, b: string): number => {
  let previous = Array.from({ length: b.length + 1 }, (_, j) => j)
  for (let i = 1; i <= a.length; i++) {
    const current = [i]
    for (let j = 1; j <= b.length; j++) {
      const replace = previous[j - 1] + (a[i - 1] === b[j - 1] ? 0 : 1)
      current[j] = Math.min(replace, previous[j] + 1, current[j - 1] + 1)
    }
    previous = current
  }
  return previous[b.length]
}

/** Tên miền gần giống gmail.com (gmaiil.com, gmial.com, gmail.con...) */
const isGmailTypo = (domain: string) =>
  domain !== 'gmail.com' &&
  (domain.startsWith('gmail.') || (domain.startsWith('g') && editDistance(domain, 'gmail.com') <= 2))

/** Trả về thông báo lỗi, hoặc null nếu email hợp lệ */
export const getEmailError = (rawEmail: string): string | null => {
  const email = rawEmail.trim().toLowerCase()
  if (!email) return 'Vui lòng nhập email cho tài khoản.'
  if (email.length > 100 || !EMAIL_PATTERN.test(email)) {
    return 'Email không đúng định dạng. Ví dụ đúng: nguyenvana@gmail.com.'
  }
  const [name, domain] = email.split('@')
  if (isGmailTypo(domain)) return `Tên miền '${domain}' không đúng. Có phải bạn muốn nhập @gmail.com?`
  if (domain === 'gmail.com') {
    const length = name.replaceAll('.', '').length
    if (!/^[a-z0-9.]+$/.test(name) || length < 6 || length > 30) {
      return 'Địa chỉ Gmail không hợp lệ: phần trước @gmail.com phải có 6–30 ký tự, chỉ gồm chữ cái không dấu, chữ số và dấu chấm.'
    }
  }
  return null
}
