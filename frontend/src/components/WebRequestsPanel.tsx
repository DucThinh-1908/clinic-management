import React, { useCallback, useEffect, useState } from 'react'
import type { WebRequestItem } from '../types'

const STATUS_LABEL: Record<WebRequestItem['status'], string> = {
  NEW: 'Mới',
  IN_PROGRESS: 'Đang xử lý',
  DONE: 'Đã xử lý',
}

const STATUS_COLOR: Record<WebRequestItem['status'], { bg: string; fg: string }> = {
  NEW: { bg: '#fef3c7', fg: '#92400e' },
  IN_PROGRESS: { bg: '#dbeafe', fg: '#1e40af' },
  DONE: { bg: '#dcfce7', fg: '#166534' },
}

interface WebRequestsPanelProps {
  /** Báo số yêu cầu mới để trang cha hiển thị trên tab */
  onNewCount?: (count: number) => void
}

/** Danh sách yêu cầu khách gửi từ form liên hệ và form đặt lịch nhanh, để lễ tân gọi lại và đánh dấu đã xử lý. */
export const WebRequestsPanel: React.FC<WebRequestsPanelProps> = ({ onNewCount }) => {
  const [items, setItems] = useState<WebRequestItem[]>([])
  const [filter, setFilter] = useState<'' | WebRequestItem['status']>('NEW')
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  const [notes, setNotes] = useState<Record<number, string>>({})
  const [savingId, setSavingId] = useState<number | null>(null)

  const load = useCallback(async () => {
    setLoading(true)
    setError('')
    try {
      const [listRes, countRes] = await Promise.all([
        fetch(`/api/contact-requests${filter ? `?status=${filter}` : ''}`),
        fetch('/api/contact-requests/new-count'),
      ])
      if (!listRes.ok) {
        const data = await listRes.json().catch(() => null)
        throw new Error(data?.message || 'Không tải được danh sách yêu cầu')
      }
      setItems(await listRes.json())
      if (countRes.ok) {
        const data = await countRes.json()
        onNewCount?.(data.count)
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Lỗi kết nối')
    } finally {
      setLoading(false)
    }
  }, [filter, onNewCount])

  useEffect(() => {
    load()
  }, [load])

  const update = async (item: WebRequestItem, status: WebRequestItem['status']) => {
    setSavingId(item.id)
    setError('')
    try {
      const res = await fetch(`/api/contact-requests/${item.id}`, {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ status, note: notes[item.id] ?? item.handleNote ?? '' }),
      })
      if (!res.ok) {
        const data = await res.json().catch(() => null)
        throw new Error(data?.message || 'Không cập nhật được yêu cầu')
      }
      await load()
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Lỗi kết nối')
    } finally {
      setSavingId(null)
    }
  }

  const filterButton = (value: '' | WebRequestItem['status'], label: string) => (
    <button
      type="button"
      onClick={() => setFilter(value)}
      style={{
        padding: '6px 14px',
        borderRadius: '999px',
        border: '1px solid ' + (filter === value ? 'var(--primary)' : '#cbd5e1'),
        background: filter === value ? 'var(--primary)' : '#ffffff',
        color: filter === value ? '#ffffff' : '#475569',
        fontSize: '13px',
        fontWeight: 600,
        cursor: 'pointer',
      }}
    >
      {label}
    </button>
  )

  return (
    <div style={{ background: '#ffffff', border: '1px solid #e2e8f0', borderRadius: '14px', padding: '22px' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: '12px', flexWrap: 'wrap', marginBottom: '16px' }}>
        <div>
          <h3 style={{ margin: '0 0 4px', fontSize: '18px' }}>Yêu cầu từ website</h3>
          <p style={{ margin: 0, fontSize: '13px', color: '#64748b' }}>
            Khách gửi từ form liên hệ và form đặt lịch nhanh. Gọi lại cho khách rồi đánh dấu đã xử lý.
          </p>
        </div>
        <div style={{ display: 'flex', gap: '8px', flexWrap: 'wrap' }}>
          {filterButton('NEW', 'Mới')}
          {filterButton('IN_PROGRESS', 'Đang xử lý')}
          {filterButton('DONE', 'Đã xử lý')}
          {filterButton('', 'Tất cả')}
          <button type="button" className="btn btn-outline" onClick={load} disabled={loading} style={{ padding: '6px 14px', fontSize: '13px' }}>
            {loading ? 'Đang tải...' : 'Tải lại'}
          </button>
        </div>
      </div>

      {error && (
        <div style={{ padding: '10px 14px', borderRadius: '8px', background: '#fef2f2', color: '#b91c1c', fontSize: '13.5px', marginBottom: '14px' }}>
          {error}
        </div>
      )}

      {!loading && items.length === 0 && !error && (
        <div style={{ padding: '28px', textAlign: 'center', color: '#64748b', fontSize: '14px' }}>Không có yêu cầu nào ở mục này.</div>
      )}

      <div style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
        {items.map((item) => {
          const color = STATUS_COLOR[item.status] ?? STATUS_COLOR.NEW
          return (
            <div key={item.id} style={{ border: '1px solid #e2e8f0', borderRadius: '10px', padding: '14px 16px' }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', gap: '12px', flexWrap: 'wrap' }}>
                <div style={{ fontSize: '14.5px' }}>
                  <strong>{item.fullName}</strong>
                  <span style={{ color: '#475569' }}> · {item.phone}</span>
                  {item.email && <span style={{ color: '#475569' }}> · {item.email}</span>}
                </div>
                <div style={{ display: 'flex', gap: '8px', alignItems: 'center', fontSize: '12px' }}>
                  <span style={{ padding: '3px 10px', borderRadius: '999px', background: '#f1f5f9', color: '#334155', fontWeight: 600 }}>
                    {item.requestType === 'BOOKING' ? 'Đặt lịch nhanh' : 'Liên hệ'}
                  </span>
                  <span style={{ padding: '3px 10px', borderRadius: '999px', background: color.bg, color: color.fg, fontWeight: 600 }}>
                    {STATUS_LABEL[item.status] ?? item.status}
                  </span>
                  <span style={{ color: '#64748b' }}>{item.createdAt ? new Date(item.createdAt).toLocaleString('vi-VN') : ''}</span>
                </div>
              </div>

              <div style={{ marginTop: '8px', fontSize: '13.5px', color: '#334155', lineHeight: 1.55 }}>
                {item.requestType === 'BOOKING' && (
                  <div>
                    Muốn khám: <strong>{item.specialty || 'Chưa chọn chuyên khoa'}</strong>
                    {item.preferredDate && <> · ngày <strong>{item.preferredDate.split('-').reverse().join('/')}</strong></>}
                  </div>
                )}
                {item.subject && <div>Chủ đề: <strong>{item.subject}</strong></div>}
                {item.branch && <div>Cơ sở: {item.branch}</div>}
                {item.message && <div style={{ whiteSpace: 'pre-wrap', marginTop: '4px' }}>{item.message}</div>}
              </div>

              <div style={{ display: 'flex', gap: '8px', alignItems: 'center', flexWrap: 'wrap', marginTop: '12px' }}>
                <input
                  type="text"
                  placeholder="Ghi chú xử lý (ví dụ: đã gọi, hẹn 9h thứ Hai)"
                  maxLength={255}
                  value={notes[item.id] ?? item.handleNote ?? ''}
                  onChange={(e) => setNotes((prev) => ({ ...prev, [item.id]: e.target.value }))}
                  style={{ flex: '1 1 260px', padding: '8px 10px', border: '1px solid #cbd5e1', borderRadius: '8px', fontSize: '13px' }}
                />
                {item.status !== 'IN_PROGRESS' && item.status !== 'DONE' && (
                  <button type="button" className="btn btn-outline" disabled={savingId === item.id} onClick={() => update(item, 'IN_PROGRESS')} style={{ padding: '7px 14px', fontSize: '13px' }}>
                    Đang xử lý
                  </button>
                )}
                {item.status !== 'DONE' ? (
                  <button type="button" className="btn btn-primary" disabled={savingId === item.id} onClick={() => update(item, 'DONE')} style={{ padding: '7px 14px', fontSize: '13px' }}>
                    Đã xử lý
                  </button>
                ) : (
                  <button type="button" className="btn btn-outline" disabled={savingId === item.id} onClick={() => update(item, 'NEW')} style={{ padding: '7px 14px', fontSize: '13px' }}>
                    Mở lại
                  </button>
                )}
              </div>
              {item.handledAt && (
                <div style={{ marginTop: '6px', fontSize: '12px', color: '#64748b' }}>
                  {item.handledByName || 'Nhân viên'} cập nhật lúc {new Date(item.handledAt).toLocaleString('vi-VN')}
                </div>
              )}
            </div>
          )
        })}
      </div>
    </div>
  )
}
