import { useEffect, useState } from 'react'
import type { DoctorSlotItem } from '../types'

export interface ClinicNow {
  /** yyyy-MM-dd */
  date: string
  /** HH:mm */
  time: string
}

// Luôn tính theo giờ phòng khám, không theo UTC: toISOString() trả về ngày hôm trước trong khoảng 00:00 - 07:00
const clinicFormatter = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Ho_Chi_Minh',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
})

export const getClinicNow = (): ClinicNow => {
  const parts = Object.fromEntries(clinicFormatter.formatToParts(new Date()).map((p) => [p.type, p.value]))
  return {
    date: `${parts.year}-${parts.month}-${parts.day}`,
    time: `${parts.hour}:${parts.minute}`,
  }
}

export const nextDay = (date: string): string => {
  const d = new Date(`${date}T00:00:00Z`)
  d.setUTCDate(d.getUTCDate() + 1)
  return d.toISOString().slice(0, 10)
}

export const formatDateVi = (date: string): string => date.split('-').reverse().join('/')

/** Khung giờ đã qua khi giờ bắt đầu không còn ở tương lai (cùng quy tắc với backend) */
export const isSlotPast = (date: string, startTime: string, now: ClinicNow): boolean =>
  date < now.date || (date === now.date && startTime.slice(0, 5) <= now.time)

export const isSlotBookable = (slot: DoctorSlotItem, date: string, now: ClinicNow): boolean =>
  Boolean(slot.isAvailable ?? slot.available) && !isSlotPast(date, slot.startTime, now)

/** Nền gạch chéo (X) cho khung giờ đã qua */
export const PAST_SLOT_BACKGROUND = ['to top right', 'to bottom right']
  .map((dir) => `linear-gradient(${dir}, transparent calc(50% - 1px), #cbd5e1 50%, transparent calc(50% + 1px))`)
  .concat('#f1f5f9')
  .join(', ')

/** Hôm nay đã quá khung giờ cuối cùng trong danh sách */
export const isDayOver = (slots: DoctorSlotItem[], date: string, now: ClinicNow): boolean =>
  date === now.date && slots.length > 0 && slots.every((s) => isSlotPast(date, s.startTime, now))

/** Giờ hiện tại của phòng khám, tự cập nhật để khoá khung giờ ngay cả khi trang đang mở */
export const useClinicNow = (): ClinicNow => {
  const [now, setNow] = useState(getClinicNow)
  useEffect(() => {
    const timer = setInterval(() => {
      const next = getClinicNow()
      setNow((prev) => (prev.date === next.date && prev.time === next.time ? prev : next))
    }, 5000)
    return () => clearInterval(timer)
  }, [])
  return now
}
