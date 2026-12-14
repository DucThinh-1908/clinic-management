import { SERVICES } from '../data/mockData'

export interface BookingDepartment {
  departmentId: number
  code: string
  name: string
  hasDoctor: boolean
}

export const fetchBookingDepartments = async (): Promise<BookingDepartment[]> => {
  const res = await fetch('/api/appointments/departments')
  if (!res.ok) throw new Error(`HTTP ${res.status}`)
  return res.json()
}

export const noDoctorMessage = (name: string): string =>
  `${/^khoa /i.test(name) ? name : `Chuyên khoa ${name}`} hiện chưa có bác sĩ nên chưa thể đặt lịch. Quý khách vui lòng chọn khoa khác hoặc gọi tổng đài 1900 1234 để được hỗ trợ.`

// "Khoa Tai Mũi Họng" và "Tai - Mũi - Họng" đều thành " tai mui hong "
const normalize = (text: string): string => {
  const plain = text
    .toLowerCase()
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .replace(/đ/g, 'd')
    .replace(/[^a-z0-9]+/g, ' ')
    .trim()
    .replace(/^khoa /, '')
  return ` ${plain} `
}

const PACKAGE_DEPARTMENT_CODES: Record<string, string> = { pediatric: 'K_NHI', women: 'K_SAN' }

/**
 * Khoa ứng với chuyên khoa / gói khám mà người dùng bấm vào.
 * 'any': gói khám không gắn với khoa nào; undefined: phòng khám không có khoa này.
 */
export const matchDepartment = (
  specialty: string,
  departments: BookingDepartment[]
): BookingDepartment | 'any' | undefined => {
  if (!specialty) return 'any'
  const pkg = SERVICES.find((s) => s.title === specialty)
  if (pkg) {
    const code = PACKAGE_DEPARTMENT_CODES[pkg.category]
    return code ? departments.find((d) => d.code === code) : 'any'
  }
  return departments.find((d) => normalize(d.name).includes(normalize(specialty)))
}
