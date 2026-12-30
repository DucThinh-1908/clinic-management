// Thứ tự ưu tiên khi hiển thị: vai trò cao nhất đứng đầu, bệnh nhân luôn đứng cuối
const ROLE_PRIORITY = ['admin', 'manager', 'doctor', 'nurse', 'receptionist', 'pharmacist', 'cashier', 'technician']

const rolePriority = (role: string) => {
  const name = role.toLowerCase()
  if (name === 'patient') return ROLE_PRIORITY.length + 1
  const index = ROLE_PRIORITY.indexOf(name)
  return index === -1 ? ROLE_PRIORITY.length : index
}

export const sortRoles = (roles: string[] | undefined): string[] =>
  [...(roles || [])].sort((a, b) => rolePriority(a) - rolePriority(b))

export const getPrimaryRole = (roles: string[] | undefined): string | undefined => sortRoles(roles)[0]
