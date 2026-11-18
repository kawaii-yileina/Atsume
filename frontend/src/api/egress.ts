import request from './request'

export function getEgressAllowlist() {
  return request.get<never, string[]>('/admin/egress')
}

export function saveEgressAllowlist(hosts: string[]) {
  return request.put<never, string[]>('/admin/egress', hosts)
}
