import React, { useState, useEffect } from 'react'
import { KEYCLOAK_URL } from '../keycloak'
import { sortRoles } from '../utils/roles'
import { getEmailError } from '../utils/email'
import { useLocation, useNavigate, Link } from 'react-router-dom'
import type { AuthUser, RoleItem, PermissionItem, MedicalRecordAccessLog } from '../types'

interface DepartmentItem {
  id: number
  name: string
  code: string
  location?: string
  status?: string
}

interface AdminAccountPortalProps {
  currentUser: AuthUser | null
}

export const AdminAccountPortal: React.FC<AdminAccountPortalProps> = ({ currentUser }) => {
  const location = useLocation()
  const navigate = useNavigate()

  const userRoles = (currentUser?.roles || []).map((r) => r.toLowerCase())
  const userPermissions = (currentUser?.permissions || []).map((p) => p.toUpperCase())

  const isAdmin = userRoles.includes('admin')
  const isAdminOrManager = isAdmin || userRoles.includes('manager')
  const hasUserPerm = isAdminOrManager || userPermissions.includes('USER_VIEW')
  const canCreateAccount = isAdminOrManager || userPermissions.includes('USER_CREATE')
  const canLockAccount = isAdminOrManager || userPermissions.includes('USER_LOCK')
  const hasRolePerm = isAdmin || userPermissions.includes('ROLE_MANAGE') || userPermissions.includes('ROLE_ASSIGN')
  const hasAuditPerm = isAdminOrManager || userPermissions.includes('RECORD_ACCESS_VIEW')

  const isAuthorized = Boolean(
    currentUser && (hasUserPerm || hasRolePerm || hasAuditPerm)
  )


  const getTabFromPath = (path: string): 'accounts' | 'roles' | 'audit' => {
    if (path.includes('/admin/phan-quyen')) return 'roles'
    if (path.includes('/admin/nhat-ky-ho-so')) return 'audit'
    return 'accounts'
  }

  const [activeTab, setActiveTab] = useState<'accounts' | 'roles' | 'audit'>(() => getTabFromPath(location.pathname))

  useEffect(() => {
    const tabFromPath = getTabFromPath(location.pathname)
    const allowed = { accounts: hasUserPerm, roles: hasRolePerm, audit: hasAuditPerm }
    setActiveTab(allowed[tabFromPath] ? tabFromPath : hasUserPerm ? 'accounts' : hasRolePerm ? 'roles' : 'audit')
  }, [location.pathname, hasUserPerm, hasRolePerm, hasAuditPerm])

  const handleTabChange = (tab: 'accounts' | 'roles' | 'audit') => {
    setActiveTab(tab)
    if (tab === 'accounts') navigate('/admin/tai-khoan')
    else if (tab === 'roles') navigate('/admin/phan-quyen')
    else if (tab === 'audit') navigate('/admin/nhat-ky-ho-so')
  }

  // Danh sách phòng ban / chuyên khoa
  const [departments, setDepartments] = useState<DepartmentItem[]>([])

  // Trạng thái tài khoản người dùng
  const [accounts, setAccounts] = useState<AuthUser[]>([])
  const [searchKeyword, setSearchKeyword] = useState('')
  const [showCreateModal, setShowCreateModal] = useState(false)
  const [newUsername, setNewUsername] = useState('')
  const [newPassword, setNewPassword] = useState('')
  const [newEmail, setNewEmail] = useState('')
  const [newEmailError, setNewEmailError] = useState<string | null>(null)
  const [newPhone, setNewPhone] = useState('')
  const [newRole, setNewRole] = useState('patient')
  const [newFullName, setNewFullName] = useState('')
  const [newGender, setNewGender] = useState('')
  const [newDeptId, setNewDeptId] = useState<number | ''>('')
  const [newDoctorSpecialty, setNewDoctorSpecialty] = useState('')
  const [newDoctorQualification, setNewDoctorQualification] = useState('')
  const [newDoctorLicenseNumber, setNewDoctorLicenseNumber] = useState('')
  const [newDoctorConsultationFee, setNewDoctorConsultationFee] = useState<number | ''>(200000)
  const [accountActionMessage, setAccountActionMessage] = useState<string | null>(null)

  // Trạng thái vai trò và quyền hạn
  const [roles, setRoles] = useState<RoleItem[]>([])
  const [permissions, setPermissions] = useState<PermissionItem[]>([])
  const [selectedUserId, setSelectedUserId] = useState<number | null>(null)
  const [userRoleSelection, setUserRoleSelection] = useState<string[]>([])
  const [roleMessage, setRoleMessage] = useState<string | null>(null)

  // Thông tin chuyên môn bác sĩ khi gán vai trò
  const [doctorDeptId, setDoctorDeptId] = useState<number | ''>('')
  const [doctorSpecialty, setDoctorSpecialty] = useState('')
  const [doctorQualification, setDoctorQualification] = useState('')
  const [doctorLicenseNumber, setDoctorLicenseNumber] = useState('')
  const [doctorConsultationFee, setDoctorConsultationFee] = useState<number | ''>('')
  const [doctorFullName, setDoctorFullName] = useState('')
  const [loadingStaffProfile, setLoadingStaffProfile] = useState(false)

  // Trạng thái nhật ký truy cập hồ sơ
  const [accessLogs, setAccessLogs] = useState<MedicalRecordAccessLog[]>([])
  const [logFilterAction, setLogFilterAction] = useState('ALL')
  const [logSearch, setLogSearch] = useState('')
  const [logCurrentPage, setLogCurrentPage] = useState(1)
  const [logPageSize, setLogPageSize] = useState(10)

  // Phân trang danh sách tài khoản
  const [accountCurrentPage, setAccountCurrentPage] = useState(1)
  const [accountPageSize, setAccountPageSize] = useState(10)

  useEffect(() => {
    setLogCurrentPage(1)
  }, [logFilterAction, logSearch])

  useEffect(() => {
    setAccountCurrentPage(1)
  }, [searchKeyword])

  

  const getAuthHeaders = (extraHeaders: Record<string, string> = {}) => {
    const token = localStorage.getItem('clinic_auth_token')
    return {
      ...(token ? { 'Authorization': `Bearer ${token}` } : {}),
      ...(currentUser?.id ? { 'X-Requester-Id': String(currentUser.id) } : {}),
      ...extraHeaders,
    }
  }

  // Fetch accounts
  const loadAccounts = async () => {
    try {
      const res = await fetch('/api/admin/accounts?requesterId=' + (currentUser?.id || ''), { headers: getAuthHeaders() })
      if (res.ok) {
        const data = await res.json()
        setAccounts(data)
      }
    } catch {
      console.error('Loi tai danh sach tai khoan')
    }
  }

  // Fetch roles and permissions
  const loadRolesAndPermissions = async () => {
    try {
      const [rRes, pRes] = await Promise.all([
        fetch('/api/admin/roles-permissions/roles?requesterId=' + (currentUser?.id || ''), { headers: getAuthHeaders() }),
        hasRolePerm ? fetch('/api/admin/roles-permissions/permissions?requesterId=' + (currentUser?.id || ''), { headers: getAuthHeaders() }) : null,
      ])
      // Quản lý chỉ xem được danh mục vai trò để tạo tài khoản, không xem ma trận quyền
      if (rRes.ok) setRoles(await rRes.json())
      if (pRes?.ok) setPermissions(await pRes.json())
    } catch {
      console.error('Loi tai danh sach vai tro / quyen')
    }
  }

  // Fetch departments
  const loadDepartments = async () => {
    try {
      const res = await fetch('/api/departments')
      if (res.ok) {
        const data = await res.json()
        setDepartments(Array.isArray(data) ? data : [])
      }
    } catch {
      console.error('Loi tai danh sach phong ban / chuyen khoa')
    }
  }

  // Fetch medical record access logs
  const loadAccessLogs = async () => {
    try {
      const res = await fetch('/api/admin/access-logs/medical-records?requesterId=' + (currentUser?.id || ''), { headers: getAuthHeaders() })
      if (res.ok) {
        setAccessLogs(await res.json())
      }
    } catch {
      console.error('Loi tai nhat ky truy cap ho so')
    }
  }

  useEffect(() => {
    if (isAuthorized) {
      if (hasUserPerm) loadAccounts()
      if (hasRolePerm || canCreateAccount) loadRolesAndPermissions()
      loadDepartments()
      if (hasAuditPerm) loadAccessLogs()
    }
  }, [isAuthorized])

  const [isSyncing, setIsSyncing] = useState(false)
  const handleSyncFromKeycloak = async () => {
    setIsSyncing(true)
    try {
      const res = await fetch('/api/admin/accounts/sync-keycloak', {
        method: 'POST',
        headers: getAuthHeaders(),
      })
      if (res.ok) {
        const data = await res.json()
        let message: string = data.message || 'Đồng bộ tài khoản thành công'
        const surplus: { id: number; username: string; email?: string; hasStaffProfile: boolean }[] = data.surplusAccounts || []
        const staffSurplus = surplus.filter((a) => a.hasStaffProfile)
        const deletable = surplus.filter((a) => !a.hasStaffProfile && a.id !== currentUser?.id)

        if (
          isAdmin &&
          deletable.length > 0 &&
          window.confirm(
            `${deletable.length} tài khoản có trong database nhưng không có trên Keycloak:\n\n` +
              deletable.map((a) => `- ${a.username}${a.email ? ` (${a.email})` : ''}`).join('\n') +
              '\n\nXóa vĩnh viễn các tài khoản này? Không thể hoàn tác. Hồ sơ bệnh nhân liên quan vẫn được giữ lại.'
          )
        ) {
          const purgeRes = await fetch('/api/admin/accounts/purge-surplus', {
            method: 'POST',
            headers: getAuthHeaders({ 'Content-Type': 'application/json' }),
            body: JSON.stringify({ userIds: deletable.map((a) => a.id) }),
          })
          const purgeData = await purgeRes.json().catch(() => ({}))
          message += ` ${purgeData.message || 'Không thể xóa tài khoản thừa: cần quyền quản trị hệ thống, hoặc tải lại trang nếu phiên đã hết hạn.'}`
        }
        if (staffSurplus.length > 0) {
          message += ` Chưa có trên Keycloak nhưng đang gắn hồ sơ nhân viên, cần tạo trên Keycloak: ${staffSurplus.map((a) => a.username).join(', ')}.`
        }
        setAccountActionMessage(message)
        await loadAccounts()
      }
    } catch {
      setAccountActionMessage('Lỗi kết nối khi đồng bộ tài khoản')
    } finally {
      setIsSyncing(false)
    }
  }

  // Tạo tài khoản mới
  const handleCreateAccount = async (e: React.FormEvent) => {
    e.preventDefault()
    setAccountActionMessage(null)

    const emailError = getEmailError(newEmail)
    setNewEmailError(emailError)
    if (emailError) return

    const isStaffRole = newRole !== 'patient'
    if (newRole === 'doctor' && !newDeptId) {
      setAccountActionMessage('Lỗi: Bác sĩ bắt buộc phải được gán Khoa/Phòng ban công tác.')
      return
    }

    try {
      const res = await fetch('/api/admin/accounts?adminId=' + (currentUser?.id || 1), {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          username: newUsername,
          password: newPassword,
          email: newEmail.trim(),
          phone: newPhone,
          roleCodes: [newRole],
          departmentId: isStaffRole && newDeptId ? Number(newDeptId) : undefined,
          specialty: newRole === 'doctor' ? newDoctorSpecialty.trim() || undefined : undefined,
          qualification: newRole === 'doctor' ? newDoctorQualification.trim() || undefined : undefined,
          licenseNumber: newRole === 'doctor' ? newDoctorLicenseNumber.trim() || undefined : undefined,
          consultationFee: newRole === 'doctor' && newDoctorConsultationFee ? Number(newDoctorConsultationFee) : undefined,
          fullName: isStaffRole ? newFullName.trim() || undefined : undefined,
          gender: isStaffRole ? newGender || undefined : undefined,
        }),
      })
      if (res.status === 401) {
        setAccountActionMessage('Lỗi: Phiên đăng nhập đã hết hạn. Vui lòng tải lại trang rồi thử lại.')
        return
      }
      const data = await res.json()
      if (res.ok) {
        setAccountActionMessage('Tạo tài khoản thành công cho: ' + newUsername)
        setShowCreateModal(false)
        setNewUsername('')
        setNewPassword('')
        setNewEmail('')
        setNewPhone('')
        setNewFullName('')
        setNewGender('')
        setNewDeptId('')
        setNewDoctorSpecialty('')
        setNewDoctorQualification('')
        setNewDoctorLicenseNumber('')
        setNewDoctorConsultationFee(200000)
        loadAccounts()
      } else {
        setAccountActionMessage('Lỗi: ' + (data.message || 'Không thể tạo tài khoản'))
      }
    } catch {
      setAccountActionMessage('Lỗi kết nối tới hệ thống.')
    }
  }

  // Lock / Unlock account
  const handleToggleStatus = async (user: AuthUser) => {
    const nextStatus = !user.isActive
    const actionText = nextStatus ? 'mở khóa' : 'khóa'

    if (!nextStatus) {
      if (currentUser?.id === user.id) {
        alert('Bạn không thể tự khóa tài khoản của chính mình.')
        return
      }
      const isCurrentManagerOnly = Boolean(
        currentUser?.roles?.some((r) => r.toLowerCase() === 'manager') &&
        !currentUser?.roles?.some((r) => r.toLowerCase() === 'admin')
      )
      const isTargetAdmin = user.roles?.some((r) => r.toLowerCase() === 'admin')
      if (isCurrentManagerOnly && isTargetAdmin) {
        alert('Quản lý không có quyền khóa tài khoản của Quản trị viên (Admin).')
        return
      }
    }

    const reason = prompt(`Xác nhận lý do ${actionText} tài khoản ${user.username}:`, nextStatus ? 'Mở khóa theo yêu cầu' : 'Tạm khóa để kiểm tra')
    if (reason === null) return

    try {
      const res = await fetch(`/api/admin/accounts/${user.id}/status?adminId=` + (currentUser?.id || ''), {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ isActive: nextStatus, reason }),
      })
      const data = await res.json()
      if (res.ok) {
        setAccountActionMessage(`Đã ${actionText} tài khoản ${user.username} thành công.`)
        loadAccounts()
      } else {
        setAccountActionMessage('Lỗi: ' + (data.message || 'Không thể cập nhật trạng thái tài khoản.'))
      }
    } catch {
      setAccountActionMessage('Lỗi cập nhật trạng thái tài khoản.')
    }
  }

  // Save user roles
  const handleSaveUserRoles = async () => {
    if (!selectedUserId) return
    setRoleMessage(null)

    if (userRoleSelection.includes('doctor') && !doctorDeptId) {
      setRoleMessage('Lỗi: Bác sĩ bắt buộc phải được gán Khoa/Phòng ban công tác.')
      return
    }

    try {
      const bodyPayload: Record<string, any> = {
        roleCodes: userRoleSelection,
      }
      if (userRoleSelection.includes('doctor')) {
        bodyPayload.departmentId = Number(doctorDeptId)
        bodyPayload.specialty = doctorSpecialty.trim() || undefined
        bodyPayload.qualification = doctorQualification.trim() || undefined
        bodyPayload.licenseNumber = doctorLicenseNumber.trim() || undefined
        bodyPayload.consultationFee = doctorConsultationFee ? Number(doctorConsultationFee) : undefined
        bodyPayload.fullName = doctorFullName.trim() || undefined
      }

      const res = await fetch(`/api/admin/roles-permissions/users/${selectedUserId}/roles?adminId=` + (currentUser?.id || 1), {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(bodyPayload),
      })
      if (res.ok) {
        setRoleMessage('Cập nhật vai trò và phòng ban bác sĩ thành công!')
        loadAccounts()
      } else {
        const d = await res.json()
        setRoleMessage('Lỗi: ' + (d.message || 'Không thể gán vai trò'))
      }
    } catch {
      setRoleMessage('Lỗi kết nối tới máy chủ.')
    }
  }

  const handleSelectUserForRoles = async (user: AuthUser) => {
    setSelectedUserId(user.id)
    setUserRoleSelection([...user.roles])
    setRoleMessage(null)
    setDoctorDeptId('')
    setDoctorSpecialty('')
    setDoctorQualification('')
    setDoctorLicenseNumber('')
    setDoctorConsultationFee('')
    setDoctorFullName('')

    try {
      setLoadingStaffProfile(true)
      const res = await fetch(`/api/staff/me?userId=${user.id}`)
      if (res.ok) {
        const staff = await res.json()
        if (staff) {
          if (staff.departmentId) setDoctorDeptId(staff.departmentId)
          if (staff.specialty) setDoctorSpecialty(staff.specialty)
          if (staff.qualification) setDoctorQualification(staff.qualification)
          if (staff.licenseNumber) setDoctorLicenseNumber(staff.licenseNumber)
          if (staff.consultationFee) setDoctorConsultationFee(staff.consultationFee)
          if (staff.fullName) setDoctorFullName(staff.fullName)
        }
      }
    } catch {
      // Bỏ qua nếu chưa có hồ sơ
    } finally {
      setLoadingStaffProfile(false)
    }
  }

  // Filter accounts
  const filteredAccounts = accounts.filter(
    (a) =>
      a.username.toLowerCase().includes(searchKeyword.toLowerCase()) ||
      (a.email && a.email.toLowerCase().includes(searchKeyword.toLowerCase())) ||
      (a.phone && a.phone.includes(searchKeyword)) ||
      a.roles.some((r) => r.toLowerCase().includes(searchKeyword.toLowerCase()))
  )
  const totalAccountPages = Math.max(1, Math.ceil(filteredAccounts.length / accountPageSize))
  const accountStartIndex = (accountCurrentPage - 1) * accountPageSize
  const accountEndIndex = Math.min(accountStartIndex + accountPageSize, filteredAccounts.length)
  const paginatedAccounts = filteredAccounts.slice(accountStartIndex, accountEndIndex)

  // Lọc nhật ký truy cập hồ sơ
  const filteredLogs = accessLogs.filter((log) => {
    const matchesAction = logFilterAction === 'ALL' || log.action === logFilterAction
    const matchesSearch =
      log.username.toLowerCase().includes(logSearch.toLowerCase()) ||
      log.recordCode.toLowerCase().includes(logSearch.toLowerCase()) ||
      log.patientName.toLowerCase().includes(logSearch.toLowerCase()) ||
      log.reason.toLowerCase().includes(logSearch.toLowerCase())
    return matchesAction && matchesSearch
  })
  const totalLogPages = Math.max(1, Math.ceil(filteredLogs.length / logPageSize))
  const logStartIndex = (logCurrentPage - 1) * logPageSize
  const logEndIndex = Math.min(logStartIndex + logPageSize, filteredLogs.length)
  const paginatedLogs = filteredLogs.slice(logStartIndex, logEndIndex)

  if (!currentUser) {
    return (
      <div style={{ background: '#f8fafb', minHeight: '80vh', padding: '60px 0', display: 'flex', alignItems: 'center' }}>
        <div className="container" style={{ maxWidth: '480px', margin: '0 auto', textAlign: 'center', background: '#fff', padding: '40px 30px', borderRadius: '16px', boxShadow: 'var(--shadow-md)' }}>
          <div style={{ width: '60px', height: '60px', borderRadius: '50%', background: 'rgba(8,127,140,.12)', color: 'var(--primary)', display: 'grid', placeItems: 'center', fontSize: '26px', margin: '0 auto 16px', fontWeight: 700 }}>
            !
          </div>
          <h2 style={{ fontSize: '22px', margin: '0 0 10px', color: 'var(--ink)' }}>Yêu cầu đăng nhập</h2>
          <p style={{ color: 'var(--muted)', fontSize: '14.5px', lineHeight: 1.6, margin: '0 0 24px' }}>
            Quý khách cần đăng nhập tài khoản Quản trị viên (Admin) hoặc Quản lý phòng khám (Manager) để truy cập chức năng này.
          </p>
          <Link className="btn btn-primary" to="/dang-nhap" style={{ width: '100%', display: 'inline-block', boxSizing: 'border-box' }}>
            Đăng nhập ngay
          </Link>
        </div>
      </div>
    )
  }

  if (!isAuthorized) {
    return (
      <div style={{ background: '#f8fafb', minHeight: '80vh', padding: '60px 0', display: 'flex', alignItems: 'center' }}>
        <div className="container" style={{ maxWidth: '480px', margin: '0 auto', textAlign: 'center', background: '#fff', padding: '40px 30px', borderRadius: '16px', boxShadow: 'var(--shadow-md)' }}>
          <div style={{ width: '60px', height: '60px', borderRadius: '50%', background: '#fee2e2', color: '#dc2626', display: 'grid', placeItems: 'center', fontSize: '26px', margin: '0 auto 16px', fontWeight: 700 }}>
            !
          </div>
          <h2 style={{ fontSize: '22px', margin: '0 0 10px', color: '#991b1b' }}>Truy cập bị từ chối</h2>
          <p style={{ color: 'var(--muted)', fontSize: '14.5px', lineHeight: 1.6, margin: '0 0 24px' }}>
            Tài khoản hiện tại ({currentUser.username}) không có quyền quản trị. Chỉ Quản trị viên (Admin) và Quản lý phòng khám (Manager) mới được phép quản lý tài khoản, phân quyền gán vai trò và xem nhật ký truy cập hồ sơ.
          </p>
          <Link className="btn btn-secondary" to="/trang-chu" style={{ width: '100%', display: 'inline-block', boxSizing: 'border-box' }}>
            Quay lại trang chủ
          </Link>
        </div>
      </div>
    )
  }

  return (
    <div style={{ background: '#f8fafb', minHeight: '85vh', padding: '40px 0' }}>
      <div className="container">
        {/* Header */}
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '24px', flexWrap: 'wrap', gap: '16px' }}>
          <div>
            <span className="eyebrow">Phân hệ quản trị hệ thống</span>
            <h1 style={{ margin: '4px 0 0', fontSize: '28px', color: 'var(--ink)' }}>
              Quản lý tài khoản và phân quyền
            </h1>
          </div>
          <div style={{ display: 'flex', gap: '8px' }}>
            {hasUserPerm && (
              <button
                className={`btn ${activeTab === 'accounts' ? 'btn-primary' : 'btn-light'}`}
                onClick={() => handleTabChange('accounts')}
              >
                Quản lý tài khoản
              </button>
            )}
            {hasRolePerm && (
              <button
                className={`btn ${activeTab === 'roles' ? 'btn-primary' : 'btn-light'}`}
                onClick={() => handleTabChange('roles')}
              >
                Phân quyền & Gán vai trò
              </button>
            )}
            {hasAuditPerm && (
              <button
                className={`btn ${activeTab === 'audit' ? 'btn-primary' : 'btn-light'}`}
                onClick={() => handleTabChange('audit')}
              >
                Nhật ký truy cập hồ sơ
              </button>
            )}
          </div>
        </div>

        {accountActionMessage && (
          <div
            style={{
              background: '#def7ec',
              color: '#03543f',
              padding: '12px 18px',
              borderRadius: '8px',
              marginBottom: '20px',
              borderLeft: '4px solid #0e9f6e',
              display: 'flex',
              justifyContent: 'space-between',
              alignItems: 'center',
            }}
          >
            <span>{accountActionMessage}</span>
            <button
              onClick={() => setAccountActionMessage(null)}
              style={{ background: 'none', border: 'none', cursor: 'pointer', fontWeight: 'bold' }}
            >
              X
            </button>
          </div>
        )}

        {/* TAB 1: QUẢN LÝ TÀI KHOẢN */}
        {activeTab === 'accounts' && (
          <div style={{ background: '#ffffff', borderRadius: '16px', padding: '28px', border: '1px solid var(--border)', boxShadow: 'var(--shadow-sm)' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '20px', flexWrap: 'wrap', gap: '16px' }}>
              <div>
                <h2 style={{ fontSize: '20px', margin: '0 0 4px', color: 'var(--ink)' }}>
                  Danh sách tài khoản người dùng
                </h2>
                <p style={{ margin: 0, color: 'var(--muted)', fontSize: '13.5px' }}>
                  Tác nhân: Quản trị viên, Quản lý | Chức năng: Tạo tài khoản, khóa và mở khóa tài khoản
                </p>
              </div>
              <div style={{ display: 'flex', gap: '12px' }}>
                <input
                  type="text"
                  placeholder="Tìm kiếm tên đăng nhập, email, vai trò..."
                  value={searchKeyword}
                  onChange={(e) => setSearchKeyword(e.target.value)}
                  style={{
                    padding: '8px 14px',
                    borderRadius: '8px',
                    border: '1px solid var(--border)',
                    fontSize: '13.5px',
                    width: '260px',
                  }}
                />
                
                <button
                  className="btn btn-sm"
                  style={{ border: '1px solid #087f8c', color: '#087f8c', background: '#f0fdfa', fontWeight: 600, display: 'inline-flex', alignItems: 'center', gap: '6px' }}
                  onClick={handleSyncFromKeycloak}
                  disabled={isSyncing}
                >
                  {isSyncing ? 'Đang đồng bộ...' : '🔄 Đồng bộ tài khoản'}
                </button>
                {canCreateAccount && (
                  <button className="btn btn-primary btn-sm" onClick={() => setShowCreateModal(true)}>
                    + Tạo tài khoản mới
                  </button>
                )}
              </div>
            </div>

            <div style={{ overflowX: 'auto' }}>
              <table style={{ width: '100%', borderCollapse: 'collapse', textAlign: 'left', fontSize: '14px' }}>
                <thead>
                  <tr style={{ background: 'var(--soft)', borderBottom: '2px solid var(--border)', color: 'var(--primary-dark)' }}>
                    <th style={{ padding: '12px 16px' }}>ID</th>
                    <th style={{ padding: '12px 16px' }}>Tên đăng nhập</th>
                    <th style={{ padding: '12px 16px' }}>Email</th>
                    <th style={{ padding: '12px 16px' }}>Số điện thoại</th>
                    <th style={{ padding: '12px 16px' }}>Vai trò hệ thống</th>
                    <th style={{ padding: '12px 16px' }}>Trạng thái</th>
                    <th style={{ padding: '12px 16px', textAlign: 'right' }}>Thao tác</th>
                  </tr>
                </thead>
                <tbody>
                  {paginatedAccounts.length === 0 ? (
                    <tr>
                      <td colSpan={7} style={{ textAlign: 'center', padding: '36px', color: 'var(--muted)' }}>
                        Không tìm thấy tài khoản nào phù hợp với từ khóa tìm kiếm.
                      </td>
                    </tr>
                  ) : (
                    paginatedAccounts.map((acc) => (
                      <tr key={acc.id} style={{ borderBottom: '1px solid var(--border)' }}>
                        <td style={{ padding: '12px 16px', color: 'var(--muted)' }}>#{acc.id}</td>
                        <td style={{ padding: '12px 16px', fontWeight: 650 }}>{acc.username}</td>
                        <td style={{ padding: '12px 16px', color: '#4b5563' }}>{acc.email || '-'}</td>
                        <td style={{ padding: '12px 16px', color: '#4b5563' }}>{acc.phone || '-'}</td>
                        <td style={{ padding: '12px 16px' }}>
                          <div style={{ display: 'flex', gap: '6px', flexWrap: 'wrap' }}>
                            {sortRoles(acc.roles).map((r) => (
                              <span
                                key={r}
                                style={{
                                  background: 'var(--primary-light)',
                                  color: 'var(--primary-dark)',
                                  padding: '3px 8px',
                                  borderRadius: '6px',
                                  fontSize: '12px',
                                  fontWeight: 600,
                                }}
                              >
                                {r}
                              </span>
                            ))}
                          </div>
                        </td>
                        <td style={{ padding: '12px 16px' }}>
                          <span
                            style={{
                              background: acc.isActive ? '#def7ec' : '#fde8e8',
                              color: acc.isActive ? '#03543f' : '#9b1c1c',
                              padding: '4px 10px',
                              borderRadius: '12px',
                              fontSize: '12px',
                              fontWeight: 700,
                            }}
                          >
                            {acc.isActive ? 'Hoạt động' : 'Đã khóa'}
                          </span>
                        </td>
                        <td style={{ padding: '12px 16px', textAlign: 'right' }}>
                          {(() => {
                            const isSelf = currentUser?.id === acc.id
                            if (!canLockAccount) return null
                            const isCurrentManagerOnly = !isAdmin
                            const isTargetAdmin = acc.roles?.some((r) => r.toLowerCase() === 'admin')
                            const cannotLock = (acc.isActive && isSelf) || (isCurrentManagerOnly && isTargetAdmin)
                            const disabledTitle = isSelf
                              ? 'Không thể tự khóa tài khoản của chính mình'
                              : isCurrentManagerOnly && isTargetAdmin
                              ? 'Quản lý không có quyền khóa tài khoản của Quản trị viên'
                              : ''

                            return (
                              <button
                                className={`btn btn-sm ${acc.isActive ? 'btn-outline' : 'btn-primary'}`}
                                style={{
                                  padding: '5px 12px',
                                  borderColor: cannotLock ? 'var(--border)' : acc.isActive ? '#e02424' : 'var(--primary)',
                                  color: cannotLock ? 'var(--muted)' : acc.isActive ? '#e02424' : '#ffffff',
                                  opacity: cannotLock ? 0.6 : 1,
                                  cursor: cannotLock ? 'not-allowed' : 'pointer',
                                }}
                                disabled={cannotLock}
                                title={disabledTitle}
                                onClick={() => handleToggleStatus(acc)}
                              >
                                {acc.isActive ? 'Khóa tài khoản' : 'Mở khóa tài khoản'}
                              </button>
                            )
                          })()}
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>

            {/* Phân trang danh sách tài khoản */}
            {filteredAccounts.length > 0 && (
              <div
                style={{
                  display: 'flex',
                  justifyContent: 'space-between',
                  alignItems: 'center',
                  padding: '16px 4px 4px',
                  marginTop: '12px',
                  flexWrap: 'wrap',
                  gap: '12px',
                  fontSize: '13.5px',
                  color: '#4b5563',
                  borderTop: '1px solid var(--border)',
                }}
              >
                <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                  <span>Hiển thị</span>
                  <select
                    value={accountPageSize}
                    onChange={(e) => {
                      setAccountPageSize(Number(e.target.value))
                      setAccountCurrentPage(1)
                    }}
                    style={{
                      padding: '5px 8px',
                      borderRadius: '6px',
                      border: '1px solid var(--border)',
                      fontSize: '13px',
                      cursor: 'pointer',
                      outline: 'none',
                    }}
                  >
                    <option value={10}>10 dòng/trang</option>
                    <option value={20}>20 dòng/trang</option>
                    <option value={50}>50 dòng/trang</option>
                  </select>
                  <span>
                    (từ <strong>{accountStartIndex + 1}</strong> - <strong>{accountEndIndex}</strong> trong tổng số <strong>{filteredAccounts.length}</strong> tài khoản)
                  </span>
                </div>

                <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
                  <button
                    className="btn btn-sm btn-light"
                    disabled={accountCurrentPage === 1}
                    onClick={() => setAccountCurrentPage(1)}
                    style={{ padding: '5px 10px', fontSize: '13px', opacity: accountCurrentPage === 1 ? 0.5 : 1 }}
                    title="Trang đầu"
                  >
                    «
                  </button>
                  <button
                    className="btn btn-sm btn-light"
                    disabled={accountCurrentPage === 1}
                    onClick={() => setAccountCurrentPage((p) => Math.max(1, p - 1))}
                    style={{ padding: '5px 10px', fontSize: '13px', opacity: accountCurrentPage === 1 ? 0.5 : 1 }}
                    title="Trang trước"
                  >
                    ‹ Trước
                  </button>

                  {Array.from({ length: totalAccountPages }, (_, i) => i + 1)
                    .filter((page) => page === 1 || page === totalAccountPages || Math.abs(page - accountCurrentPage) <= 1)
                    .map((page, idx, arr) => {
                      const prev = arr[idx - 1]
                      const showEllipsis = prev && page - prev > 1
                      return (
                        <React.Fragment key={page}>
                          {showEllipsis && <span style={{ padding: '0 4px', color: 'var(--muted)' }}>...</span>}
                          <button
                            className={`btn btn-sm ${accountCurrentPage === page ? 'btn-primary' : 'btn-light'}`}
                            onClick={() => setAccountCurrentPage(page)}
                            style={{
                              padding: '5px 11px',
                              fontSize: '13px',
                              fontWeight: accountCurrentPage === page ? 700 : 500,
                              minWidth: '32px',
                            }}
                          >
                            {page}
                          </button>
                        </React.Fragment>
                      )
                    })}

                  <button
                    className="btn btn-sm btn-light"
                    disabled={accountCurrentPage === totalAccountPages}
                    onClick={() => setAccountCurrentPage((p) => Math.min(totalAccountPages, p + 1))}
                    style={{ padding: '5px 10px', fontSize: '13px', opacity: accountCurrentPage === totalAccountPages ? 0.5 : 1 }}
                    title="Trang sau"
                  >
                    Sau ›
                  </button>
                  <button
                    className="btn btn-sm btn-light"
                    disabled={accountCurrentPage === totalAccountPages}
                    onClick={() => setAccountCurrentPage(totalAccountPages)}
                    style={{ padding: '5px 10px', fontSize: '13px', opacity: accountCurrentPage === totalAccountPages ? 0.5 : 1 }}
                    title="Trang cuối"
                  >
                    »
                  </button>
                </div>
              </div>
            )}
          </div>
        )}

        {/* TAB 2: PHÂN QUYỀN & GÁN VAI TRÒ */}
        {activeTab === 'roles' && (
          <div>
            <div style={{
              background: 'linear-gradient(135deg, #eef9fa 0%, #e0f2fe 100%)',
              border: '1.5px solid #087f8c',
              borderRadius: '16px',
              padding: '20px 24px',
              marginBottom: '24px',
              display: 'flex',
              justifyContent: 'space-between',
              alignItems: 'center',
              flexWrap: 'wrap',
              gap: '16px',
              boxShadow: '0 4px 12px rgba(8, 127, 140, 0.1)'
            }}>
              <div>
                <h3 style={{ margin: '0 0 6px', color: '#087f8c', fontSize: '17px', fontWeight: 700 }}>
                  Cấu hình phân quyền chi tiết
                </h3>
                <p style={{ margin: 0, color: '#334155', fontSize: '13.5px', lineHeight: 1.5 }}>
                  Mở trang cấu hình phân quyền tập trung để tích chọn quyền hạn cho từng vai trò trong hệ thống.
                </p>
              </div>
              <a
                href={`${KEYCLOAK_URL}/admin/master/console/#/clinic-realm/roles`}
                target="_blank"
                rel="noopener noreferrer"
                className="btn btn-primary"
                style={{
                  background: '#087f8c',
                  borderColor: '#087f8c',
                  padding: '10px 20px',
                  fontWeight: 600,
                  textDecoration: 'none',
                  display: 'inline-flex',
                  alignItems: 'center',
                  gap: '8px',
                  borderRadius: '10px',
                  whiteSpace: 'nowrap'
                }}
              >
                Mở trang cấu hình ↗
              </a>
            </div>
          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '24px' }}>
            {/* Left: User role assignment */}
            <div style={{ background: '#ffffff', borderRadius: '16px', padding: '28px', border: '1px solid var(--border)' }}>
              <h2 style={{ fontSize: '18px', margin: '0 0 4px', color: 'var(--ink)' }}>
                Gán vai trò cho tài khoản
              </h2>
              <p style={{ color: 'var(--muted)', fontSize: '13px', margin: '0 0 20px' }}>
                Chọn tài khoản người dùng và chỉ định các vai trò tương ứng trong hệ thống
              </p>

              {roleMessage && (
                <div
                  style={{
                    background: roleMessage.startsWith('Lỗi') ? '#fde8e8' : '#def7ec',
                    color: roleMessage.startsWith('Lỗi') ? '#9b1c1c' : '#03543f',
                    padding: '10px 14px',
                    borderRadius: '8px',
                    marginBottom: '16px',
                    fontSize: '13.5px',
                  }}
                >
                  {roleMessage}
                </div>
              )}

              <div className="field">
                <label>Chọn tài khoản cần phân vai trò</label>
                <select
                  value={selectedUserId || ''}
                  onChange={(e) => {
                    const uid = Number(e.target.value)
                    const found = accounts.find((a) => a.id === uid)
                    if (found) handleSelectUserForRoles(found)
                  }}
                >
                  <option value="">-- Chọn tài khoản --</option>
                  {accounts.map((acc) => (
                    <option key={acc.id} value={acc.id}>
                      {acc.username} ({sortRoles(acc.roles).join(', ')})
                    </option>
                  ))}
                </select>
              </div>

              {selectedUserId && (
                <div style={{ marginTop: '16px' }}>
                  <label style={{ fontSize: '13px', fontWeight: 700, color: 'var(--ink)', display: 'block', marginBottom: '8px' }}>
                    Danh sách vai trò gán cho người dùng:
                  </label>
                  <div style={{ display: 'grid', gridTemplateColumns: 'repeat(2, 1fr)', gap: '10px', marginBottom: '16px' }}>
                    {roles.map((role) => {
                      const isChecked = userRoleSelection.includes(role.code)
                      return (
                        <label
                          key={role.code}
                          style={{
                            display: 'flex',
                            alignItems: 'center',
                            gap: '8px',
                            padding: '8px 12px',
                            borderRadius: '8px',
                            border: isChecked ? '1px solid var(--primary)' : '1px solid var(--border)',
                            background: isChecked ? 'var(--soft)' : '#fff',
                            cursor: 'pointer',
                            fontSize: '13.5px',
                          }}
                        >
                          <input
                            type="checkbox"
                            checked={isChecked}
                            onChange={(e) => {
                              if (e.target.checked) {
                                setUserRoleSelection([...userRoleSelection, role.code])
                              } else {
                                setUserRoleSelection(userRoleSelection.filter((c) => c !== role.code))
                              }
                            }}
                          />
                          <div>
                            <strong>{role.name}</strong>
                            <div style={{ fontSize: '11px', color: 'var(--muted)' }}>{role.code}</div>
                          </div>
                        </label>
                      )
                    })}
                  </div>

                  {/* THIẾT LẬP KHOA PHÒNG & CHUYÊN MÔN BÁC SĨ (BẮT BUỘC) */}
                  {userRoleSelection.includes('doctor') && (
                    <div
                      style={{
                        marginTop: '16px',
                        marginBottom: '20px',
                        padding: '18px',
                        background: '#f0fdfa',
                        border: '1px solid #99f6e4',
                        borderRadius: '12px',
                      }}
                    >
                      <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: '12px' }}>
                        <span style={{ fontWeight: 700, fontSize: '13px', color: '#0f766e', textTransform: 'uppercase' }}>
                          Thiết lập Khoa/Phòng ban & Chuyên môn Bác sĩ (Bắt buộc)
                        </span>
                        {loadingStaffProfile && (
                          <span style={{ fontSize: '12px', color: '#0f766e' }}>Đang nạp hồ sơ...</span>
                        )}
                      </div>

                      <div className="field" style={{ marginBottom: '12px' }}>
                        <label style={{ fontSize: '12.5px', fontWeight: 600 }}>
                          Khoa / Phòng ban công tác <span style={{ color: '#e53e3e' }}>*</span>
                        </label>
                        <select
                          value={doctorDeptId}
                          onChange={(e) => {
                            const val = e.target.value ? Number(e.target.value) : ''
                            setDoctorDeptId(val)
                            if (val && !doctorSpecialty) {
                              const dept = departments.find((d) => d.id === val)
                              if (dept) setDoctorSpecialty(dept.name)
                            }
                          }}
                          required
                          style={{ borderColor: !doctorDeptId ? '#e53e3e' : undefined }}
                        >
                          <option value="">-- Chọn Khoa / Phòng ban --</option>
                          {departments.map((dept) => (
                            <option key={dept.id} value={dept.id}>
                              {dept.name} ({dept.code}){dept.location ? ` - ${dept.location}` : ''}
                            </option>
                          ))}
                        </select>
                        {!doctorDeptId && (
                          <div style={{ color: '#e53e3e', fontSize: '11.5px', marginTop: '4px' }}>
                            Bác sĩ phải thuộc một Khoa/Phòng ban để hiển thị trong lịch làm việc và đặt lịch khám.
                          </div>
                        )}
                      </div>

                      <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '12px', marginBottom: '12px' }}>
                        <div className="field" style={{ marginBottom: 0 }}>
                          <label style={{ fontSize: '12.5px', fontWeight: 600 }}>Họ và tên bác sĩ</label>
                          <input
                            type="text"
                            value={doctorFullName}
                            onChange={(e) => setDoctorFullName(e.target.value)}
                            placeholder="Ví dụ: BS.CKII Nguyễn Văn A"
                          />
                        </div>
                        <div className="field" style={{ marginBottom: 0 }}>
                          <label style={{ fontSize: '12.5px', fontWeight: 600 }}>Chuyên môn / Chuyên khoa</label>
                          <input
                            type="text"
                            value={doctorSpecialty}
                            onChange={(e) => setDoctorSpecialty(e.target.value)}
                            placeholder="Ví dụ: Tim mạch tổng quát, Tai Mũi Họng..."
                          />
                        </div>
                      </div>

                      <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '12px', marginBottom: '12px' }}>
                        <div className="field" style={{ marginBottom: 0 }}>
                          <label style={{ fontSize: '12.5px', fontWeight: 600 }}>Học vị / Chức danh</label>
                          <input
                            type="text"
                            value={doctorQualification}
                            onChange={(e) => setDoctorQualification(e.target.value)}
                            placeholder="Ví dụ: Bác sĩ CKI, Thạc sĩ Y học"
                          />
                        </div>
                        <div className="field" style={{ marginBottom: 0 }}>
                          <label style={{ fontSize: '12.5px', fontWeight: 600 }}>Số CCHN</label>
                          <input
                            type="text"
                            value={doctorLicenseNumber}
                            onChange={(e) => setDoctorLicenseNumber(e.target.value)}
                            placeholder="Ví dụ: 012345/BYT-CCHN"
                          />
                        </div>
                      </div>

                      <div className="field" style={{ marginBottom: 0 }}>
                        <label style={{ fontSize: '12.5px', fontWeight: 600 }}>Giá khám tư vấn (VNĐ)</label>
                        <input
                          type="number"
                          step="10000"
                          min="0"
                          value={doctorConsultationFee}
                          onChange={(e) => setDoctorConsultationFee(e.target.value ? Number(e.target.value) : '')}
                          placeholder="200000"
                        />
                      </div>
                    </div>
                  )}

                  <button className="btn btn-primary" onClick={handleSaveUserRoles} style={{ width: '100%' }}>
                    Lưu vai trò cho tài khoản
                  </button>
                </div>
              )}
            </div>

            {/* Right: Roles & Permissions directory */}
            <div style={{ background: '#ffffff', borderRadius: '16px', padding: '28px', border: '1px solid var(--border)' }}>
              <h2 style={{ fontSize: '18px', margin: '0 0 4px', color: 'var(--ink)' }}>
                Danh mục {roles.length} vai trò & {permissions.length} quyền hệ thống
              </h2>
              <p style={{ color: 'var(--muted)', fontSize: '13px', margin: '0 0 20px' }}>
                Cấu trúc phân quyền chức năng theo từng vai trò trong phòng khám
              </p>

              <div style={{ maxHeight: '480px', overflowY: 'auto', display: 'flex', flexDirection: 'column', gap: '12px' }}>
                {roles.map((role) => (
                  <div key={role.code} style={{ border: '1px solid var(--border)', borderRadius: '10px', padding: '14px' }}>
                    <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '6px' }}>
                      <strong style={{ color: 'var(--primary-dark)', fontSize: '14.5px' }}>{role.name}</strong>
                      <span style={{ fontSize: '11.5px', background: 'var(--soft)', padding: '2px 8px', borderRadius: '4px', fontWeight: 650 }}>
                        {role.code}
                      </span>
                    </div>
                    <div style={{ fontSize: '12.5px', color: 'var(--muted)', marginBottom: '8px' }}>
                      {role.description}
                    </div>
                    <div style={{ display: 'flex', gap: '6px', flexWrap: 'wrap' }}>
                      {role.permissions && role.permissions.length > 0 ? (
                        role.permissions.map((p) => (
                          <span
                            key={p.code}
                            style={{
                              background: '#edf2f7',
                              color: '#2d3748',
                              fontSize: '11px',
                              padding: '2px 6px',
                              borderRadius: '4px',
                            }}
                          >
                            {p.name}
                          </span>
                        ))
                      ) : (
                        <span style={{ fontSize: '11px', color: 'var(--muted)' }}>Chưa gán quyền riêng biệt</span>
                      )}
                    </div>
                  </div>
                ))}
              </div>
            </div>
          </div>
          </div>
        )}

        {/* TAB 3: NHẬT KÝ TRUY CẬP HỒ SƠ */}
        {activeTab === 'audit' && (
          <div style={{ background: '#ffffff', borderRadius: '16px', padding: '28px', border: '1px solid var(--border)' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '20px', flexWrap: 'wrap', gap: '16px' }}>
              <div>
                <h2 style={{ fontSize: '20px', margin: '0 0 4px', color: 'var(--ink)' }}>
                  Nhật ký truy cập hồ sơ bệnh án
                </h2>
                <p style={{ margin: 0, color: 'var(--muted)', fontSize: '13.5px' }}>
                  Tác nhân: Quản trị viên, Quản lý | Lưu vết lịch sử truy cập, xem và sửa đổi hồ sơ
                </p>
              </div>

              <div style={{ display: 'flex', gap: '10px' }}>
                <select
                  value={logFilterAction}
                  onChange={(e) => setLogFilterAction(e.target.value)}
                  style={{
                    padding: '8px 12px',
                    borderRadius: '8px',
                    border: '1px solid var(--border)',
                    fontSize: '13.5px',
                  }}
                >
                  <option value="ALL">Tất cả hành động</option>
                  <option value="VIEW_RECORD">Xem lịch sử khám (VIEW)</option>
                  <option value="CREATE_PATIENT">Đăng ký mới (CREATE)</option>
                  <option value="UPDATE_PATIENT_INFO">Sửa thông tin hành chính</option>
                  <option value="UPDATE_MEDICAL_HISTORY">Tiền sử & Dị ứng</option>
                  <option value="UPDATE_HEALTH_INSURANCE">Thẻ BHYT</option>
                  <option value="MERGE_PATIENTS">Gộp hồ sơ trùng</option>
                  <option value="DEACTIVATE_PATIENT">Khóa hồ sơ</option>
                  <option value="ACTIVATE_PATIENT">Mở khóa hồ sơ</option>
                  <option value="EDIT_RECORD">Chỉnh sửa hồ sơ (EDIT)</option>
                  <option value="PRINT_RECORD">In hồ sơ (PRINT)</option>
                </select>

                <input
                  type="text"
                  placeholder="Tìm mã hồ sơ, bác sĩ, bệnh nhân..."
                  value={logSearch}
                  onChange={(e) => setLogSearch(e.target.value)}
                  style={{
                    padding: '8px 14px',
                    borderRadius: '8px',
                    border: '1px solid var(--border)',
                    fontSize: '13.5px',
                    width: '260px',
                  }}
                />
              </div>
            </div>

            <div style={{ overflowX: 'auto' }}>
              <table style={{ width: '100%', borderCollapse: 'collapse', textAlign: 'left', fontSize: '13.5px' }}>
                <thead>
                  <tr style={{ background: 'var(--soft)', borderBottom: '2px solid var(--border)', color: 'var(--primary-dark)' }}>
                    <th style={{ padding: '12px 14px' }}>Thời gian</th>
                    <th style={{ padding: '12px 14px' }}>Người truy cập</th>
                    <th style={{ padding: '12px 14px' }}>Vai trò</th>
                    <th style={{ padding: '12px 14px' }}>Hành động</th>
                    <th style={{ padding: '12px 14px' }}>Mã hồ sơ</th>
                    <th style={{ padding: '12px 14px' }}>Bệnh nhân</th>
                    <th style={{ padding: '12px 14px' }}>Lý do thao tác</th>
                    <th style={{ padding: '12px 14px' }}>Địa chỉ IP</th>
                  </tr>
                </thead>
                <tbody>
                  {paginatedLogs.length === 0 ? (
                    <tr>
                      <td colSpan={8} style={{ textAlign: 'center', padding: '36px', color: 'var(--muted)' }}>
                        Không tìm thấy nhật ký truy cập nào phù hợp với bộ lọc.
                      </td>
                    </tr>
                  ) : (
                    paginatedLogs.map((log) => (
                      <tr key={log.id} style={{ borderBottom: '1px solid var(--border)' }}>
                        <td style={{ padding: '12px 14px', color: 'var(--muted)', whiteSpace: 'nowrap' }}>
                          {new Date(log.createdAt).toLocaleString('vi-VN')}
                        </td>
                        <td style={{ padding: '12px 14px', fontWeight: 650 }}>{log.username}</td>
                        <td style={{ padding: '12px 14px' }}>
                          <span style={{ background: '#edf2f7', padding: '3px 8px', borderRadius: '4px', fontSize: '12px' }}>
                            {log.roleName}
                          </span>
                        </td>
                        <td style={{ padding: '12px 14px' }}>
                          <span
                            style={{
                              background:
                                log.action === 'VIEW_RECORD'
                                  ? '#e1effe'
                                  : log.action.includes('UPDATE')
                                  ? '#fef3c7'
                                  : log.action === 'CREATE_PATIENT'
                                  ? '#def7ec'
                                  : log.action === 'DEACTIVATE_PATIENT'
                                  ? '#fee2e2'
                                  : log.action === 'MERGE_PATIENTS'
                                  ? '#f3e8ff'
                                  : '#e0f2fe',
                              color:
                                log.action === 'VIEW_RECORD'
                                  ? '#1e429f'
                                  : log.action.includes('UPDATE')
                                  ? '#92400e'
                                  : log.action === 'CREATE_PATIENT'
                                  ? '#03543f'
                                  : log.action === 'DEACTIVATE_PATIENT'
                                  ? '#991b1b'
                                  : log.action === 'MERGE_PATIENTS'
                                  ? '#6b21a8'
                                  : '#075985',
                              padding: '3px 8px',
                              borderRadius: '4px',
                              fontSize: '11.5px',
                              fontWeight: 700,
                            }}
                          >
                            {log.action}
                          </span>
                        </td>
                        <td style={{ padding: '12px 14px', fontWeight: 600, color: 'var(--primary)' }}>
                          {log.recordCode}
                        </td>
                        <td style={{ padding: '12px 14px' }}>{log.patientName}</td>
                        <td style={{ padding: '12px 14px', color: 'var(--ink)' }}>{log.reason}</td>
                        <td style={{ padding: '12px 14px', color: 'var(--muted)', fontSize: '12px' }}>
                          {log.ipAddress}
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>

            {/* Phân trang nhật ký truy cập */}
            {filteredLogs.length > 0 && (
              <div
                style={{
                  display: 'flex',
                  justifyContent: 'space-between',
                  alignItems: 'center',
                  padding: '16px 4px 4px',
                  marginTop: '12px',
                  flexWrap: 'wrap',
                  gap: '12px',
                  fontSize: '13.5px',
                  color: '#4b5563',
                  borderTop: '1px solid var(--border)',
                }}
              >
                <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                  <span>Hiển thị</span>
                  <select
                    value={logPageSize}
                    onChange={(e) => {
                      setLogPageSize(Number(e.target.value))
                      setLogCurrentPage(1)
                    }}
                    style={{
                      padding: '5px 8px',
                      borderRadius: '6px',
                      border: '1px solid var(--border)',
                      fontSize: '13px',
                      cursor: 'pointer',
                      outline: 'none',
                    }}
                  >
                    <option value={10}>10 dòng/trang</option>
                    <option value={20}>20 dòng/trang</option>
                    <option value={50}>50 dòng/trang</option>
                  </select>
                  <span>
                    (từ <strong>{logStartIndex + 1}</strong> - <strong>{logEndIndex}</strong> trong tổng số <strong>{filteredLogs.length}</strong> nhật ký)
                  </span>
                </div>

                <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
                  <button
                    className="btn btn-sm btn-light"
                    disabled={logCurrentPage === 1}
                    onClick={() => setLogCurrentPage(1)}
                    style={{ padding: '5px 10px', fontSize: '13px', opacity: logCurrentPage === 1 ? 0.5 : 1 }}
                    title="Trang đầu"
                  >
                    «
                  </button>
                  <button
                    className="btn btn-sm btn-light"
                    disabled={logCurrentPage === 1}
                    onClick={() => setLogCurrentPage((p) => Math.max(1, p - 1))}
                    style={{ padding: '5px 10px', fontSize: '13px', opacity: logCurrentPage === 1 ? 0.5 : 1 }}
                    title="Trang trước"
                  >
                    ‹ Trước
                  </button>

                  {Array.from({ length: totalLogPages }, (_, i) => i + 1)
                    .filter((page) => page === 1 || page === totalLogPages || Math.abs(page - logCurrentPage) <= 1)
                    .map((page, idx, arr) => {
                      const prev = arr[idx - 1]
                      const showEllipsis = prev && page - prev > 1
                      return (
                        <React.Fragment key={page}>
                          {showEllipsis && <span style={{ padding: '0 4px', color: 'var(--muted)' }}>...</span>}
                          <button
                            className={`btn btn-sm ${logCurrentPage === page ? 'btn-primary' : 'btn-light'}`}
                            onClick={() => setLogCurrentPage(page)}
                            style={{
                              padding: '5px 11px',
                              fontSize: '13px',
                              fontWeight: logCurrentPage === page ? 700 : 500,
                              minWidth: '32px',
                            }}
                          >
                            {page}
                          </button>
                        </React.Fragment>
                      )
                    })}

                  <button
                    className="btn btn-sm btn-light"
                    disabled={logCurrentPage === totalLogPages}
                    onClick={() => setLogCurrentPage((p) => Math.min(totalLogPages, p + 1))}
                    style={{ padding: '5px 10px', fontSize: '13px', opacity: logCurrentPage === totalLogPages ? 0.5 : 1 }}
                    title="Trang sau"
                  >
                    Sau ›
                  </button>
                  <button
                    className="btn btn-sm btn-light"
                    disabled={logCurrentPage === totalLogPages}
                    onClick={() => setLogCurrentPage(totalLogPages)}
                    style={{ padding: '5px 10px', fontSize: '13px', opacity: logCurrentPage === totalLogPages ? 0.5 : 1 }}
                    title="Trang cuối"
                  >
                    »
                  </button>
                </div>
              </div>
            )}
          </div>
        )}

        {/* Create Account Modal */}
        {showCreateModal && (
          <div className="modal-overlay" onClick={() => setShowCreateModal(false)}>
            <div className="modal-content" onClick={(e) => e.stopPropagation()} style={{ maxWidth: newRole === 'doctor' ? '560px' : '480px', maxHeight: '90vh', overflowY: 'auto' }}>
              <button className="modal-close" onClick={() => setShowCreateModal(false)}>
                X
              </button>
              <div style={{ marginBottom: '18px' }}>
                <span className="eyebrow">Quản trị hệ thống</span>
                <h3 style={{ margin: '4px 0 0', fontSize: '20px' }}>Tạo tài khoản người dùng mới</h3>
              </div>

              {accountActionMessage && accountActionMessage.startsWith('Lỗi') && (
                <div
                  style={{
                    background: '#fde8e8',
                    color: '#9b1c1c',
                    padding: '10px 14px',
                    borderRadius: '8px',
                    marginBottom: '16px',
                    fontSize: '13px',
                  }}
                >
                  {accountActionMessage}
                </div>
              )}

              <form onSubmit={handleCreateAccount}>
                <div className="field">
                  <label>Tên đăng nhập</label>
                  <input
                    type="text"
                    required
                    value={newUsername}
                    onChange={(e) => setNewUsername(e.target.value)}
                    placeholder="Ví dụ: bs.minh, letan02"
                  />
                </div>

                <div className="field">
                  <label>Mật khẩu ban đầu</label>
                  <input
                    type="password"
                    required
                    value={newPassword}
                    onChange={(e) => setNewPassword(e.target.value)}
                    placeholder="Nhập mật khẩu ban đầu"
                  />
                </div>

                <div className="field">
                  <label>
                    Email <span style={{ color: '#e53e3e' }}>*</span>
                  </label>
                  <input
                    type="email"
                    value={newEmail}
                    required
                    onChange={(e) => {
                      setNewEmail(e.target.value)
                      setNewEmailError(null)
                    }}
                    onBlur={() => setNewEmailError(newEmail ? getEmailError(newEmail) : null)}
                    placeholder="nguyenvana@gmail.com"
                  />
                  {newEmailError && (
                    <div style={{ color: '#9b1c1c', fontSize: '12.5px', marginTop: '4px' }}>{newEmailError}</div>
                  )}
                </div>

                <div className="field">
                  <label>Số điện thoại</label>
                  <input
                    type="text"
                    value={newPhone}
                    onChange={(e) => setNewPhone(e.target.value)}
                    placeholder="0901234567"
                  />
                </div>

                <div className="field">
                  <label>Vai trò khởi tạo</label>
                  <select value={newRole} onChange={(e) => setNewRole(e.target.value)}>
                    {roles.filter((r) => isAdmin || r.code !== 'admin').map((r) => (
                      <option key={r.code} value={r.code}>
                        {r.name} ({r.code})
                      </option>
                    ))}
                  </select>
                </div>

                {/* Hồ sơ nhân viên cho các vai trò nội bộ khác bác sĩ */}
                {newRole !== 'patient' && newRole !== 'doctor' && (
                  <div
                    style={{
                      marginTop: '14px',
                      marginBottom: '18px',
                      padding: '16px',
                      background: '#f0fdfa',
                      border: '1px solid #99f6e4',
                      borderRadius: '10px',
                    }}
                  >
                    <div style={{ fontWeight: 700, fontSize: '13px', color: '#0f766e', textTransform: 'uppercase', marginBottom: '10px' }}>
                      Hồ sơ nhân viên
                    </div>
                    <div className="field" style={{ marginBottom: '10px' }}>
                      <label style={{ fontSize: '12px', fontWeight: 600 }}>
                        Họ và tên <span style={{ color: '#e53e3e' }}>*</span>
                      </label>
                      <input
                        type="text"
                        required
                        value={newFullName}
                        onChange={(e) => setNewFullName(e.target.value)}
                        placeholder="Ví dụ: Nguyễn Thị Mai"
                      />
                    </div>
                    <div className="field" style={{ marginBottom: '10px' }}>
                      <label style={{ fontSize: '12px', fontWeight: 600 }}>
                        Giới tính <span style={{ color: '#e53e3e' }}>*</span>
                      </label>
                      <select required value={newGender} onChange={(e) => setNewGender(e.target.value)}>
                        <option value="">-- Chọn giới tính --</option>
                        <option value="MALE">Nam</option>
                        <option value="FEMALE">Nữ</option>
                        <option value="OTHER">Khác</option>
                      </select>
                    </div>
                    <div className="field" style={{ marginBottom: 0 }}>
                      <label style={{ fontSize: '12px', fontWeight: 600 }}>Khoa / Phòng ban (không bắt buộc)</label>
                      <select value={newDeptId} onChange={(e) => setNewDeptId(e.target.value ? Number(e.target.value) : '')}>
                        <option value="">-- Chưa phân bổ --</option>
                        {departments.map((dept) => (
                          <option key={dept.id} value={dept.id}>
                            {dept.name} ({dept.code})
                          </option>
                        ))}
                      </select>
                    </div>
                  </div>
                )}

                {/* Phần thiết lập Khoa phòng & Chuyên môn khi chọn Bác sĩ */}
                {newRole === 'doctor' && (
                  <div
                    style={{
                      marginTop: '14px',
                      marginBottom: '18px',
                      padding: '16px',
                      background: '#f0fdfa',
                      border: '1px solid #99f6e4',
                      borderRadius: '10px',
                    }}
                  >
                    <div style={{ fontWeight: 700, fontSize: '13px', color: '#0f766e', textTransform: 'uppercase', marginBottom: '10px' }}>
                      Thiết lập Khoa/Phòng ban & Bác sĩ (Bắt buộc)
                    </div>

                    <div className="field" style={{ marginBottom: '10px' }}>
                      <label style={{ fontSize: '12px', fontWeight: 600 }}>
                        Khoa / Phòng ban công tác <span style={{ color: '#e53e3e' }}>*</span>
                      </label>
                      <select
                        required
                        value={newDeptId}
                        onChange={(e) => {
                          const val = e.target.value ? Number(e.target.value) : ''
                          setNewDeptId(val)
                          if (val && !newDoctorSpecialty) {
                            const dept = departments.find((d) => d.id === val)
                            if (dept) setNewDoctorSpecialty(dept.name)
                          }
                        }}
                      >
                        <option value="">-- Chọn Khoa / Phòng ban --</option>
                        {departments.map((dept) => (
                          <option key={dept.id} value={dept.id}>
                            {dept.name} ({dept.code}){dept.location ? ` - ${dept.location}` : ''}
                          </option>
                        ))}
                      </select>
                    </div>

                    <div className="field" style={{ marginBottom: '10px' }}>
                      <label style={{ fontSize: '12px', fontWeight: 600 }}>
                        Họ và tên bác sĩ <span style={{ color: '#e53e3e' }}>*</span>
                      </label>
                      <input
                        type="text"
                        required
                        value={newFullName}
                        onChange={(e) => setNewFullName(e.target.value)}
                        placeholder="Ví dụ: BS.CKI Nguyễn Văn A"
                      />
                    </div>

                    <div className="field" style={{ marginBottom: '10px' }}>
                      <label style={{ fontSize: '12px', fontWeight: 600 }}>
                        Giới tính <span style={{ color: '#e53e3e' }}>*</span>
                      </label>
                      <select required value={newGender} onChange={(e) => setNewGender(e.target.value)}>
                        <option value="">-- Chọn giới tính --</option>
                        <option value="MALE">Nam</option>
                        <option value="FEMALE">Nữ</option>
                        <option value="OTHER">Khác</option>
                      </select>
                    </div>

                    <div className="field" style={{ marginBottom: '10px' }}>
                      <label style={{ fontSize: '12px', fontWeight: 600 }}>Chuyên môn / Chuyên khoa điều trị</label>
                      <input
                        type="text"
                        value={newDoctorSpecialty}
                        onChange={(e) => setNewDoctorSpecialty(e.target.value)}
                        placeholder="Ví dụ: Tim mạch, Răng Hàm Mặt..."
                      />
                    </div>

                    <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '10px', marginBottom: '10px' }}>
                      <div className="field" style={{ marginBottom: 0 }}>
                        <label style={{ fontSize: '12px', fontWeight: 600 }}>Học vị / Học hàm</label>
                        <input
                          type="text"
                          value={newDoctorQualification}
                          onChange={(e) => setNewDoctorQualification(e.target.value)}
                          placeholder="Ví dụ: Bác sĩ CKI"
                        />
                      </div>
                      <div className="field" style={{ marginBottom: 0 }}>
                        <label style={{ fontSize: '12px', fontWeight: 600 }}>Số CCHN</label>
                        <input
                          type="text"
                          value={newDoctorLicenseNumber}
                          onChange={(e) => setNewDoctorLicenseNumber(e.target.value)}
                          placeholder="012345/BYT"
                        />
                      </div>
                    </div>

                    <div className="field" style={{ marginBottom: 0 }}>
                      <label style={{ fontSize: '12px', fontWeight: 600 }}>Giá khám ban đầu (VNĐ)</label>
                      <input
                        type="number"
                        step="10000"
                        min="0"
                        value={newDoctorConsultationFee}
                        onChange={(e) => setNewDoctorConsultationFee(e.target.value ? Number(e.target.value) : '')}
                        placeholder="200000"
                      />
                    </div>
                  </div>
                )}

                <div style={{ display: 'flex', gap: '10px', marginTop: '24px' }}>
                  <button type="button" className="btn btn-light" style={{ flex: 1 }} onClick={() => setShowCreateModal(false)}>
                    Hủy
                  </button>
                  <button type="submit" className="btn btn-primary" style={{ flex: 2 }}>
                    Xác nhận tạo
                  </button>
                </div>
              </form>
            </div>
          </div>
        )}
      </div>
    </div>
  )
}
