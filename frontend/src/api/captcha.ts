import request from './request'

export interface CaptchaChallenge {
  id: string
  source: string
  url: string
  imageBase64?: string
  status: string
}

export interface CaptchaSession {
  id: string
  source: string
  url: string
  imageDataUrl: string
  status: 'PENDING' | 'VERIFIED' | 'EXPIRED'
  message: string
}

export function startCaptchaSession(data: { source: string; url: string }) {
  return request.post<never, CaptchaSession>('/search/captcha/sessions', data, {
    timeout: 60000,
  })
}

export function submitCaptchaSession(id: string, code: string) {
  return request.post<never, CaptchaSession>(`/search/captcha/sessions/${id}/submit`, { code }, {
    timeout: 60000,
  })
}

export function clickCaptchaSession(id: string, x: number, y: number) {
  return request.post<never, CaptchaSession>(`/search/captcha/sessions/${id}/click`, { x, y }, {
    timeout: 60000,
  })
}

export function typeCaptchaSession(id: string, text: string) {
  return request.post<never, CaptchaSession>(`/search/captcha/sessions/${id}/type`, { text }, {
    timeout: 60000,
  })
}

export function cancelCaptchaSession(id: string) {
  return request.delete<never, boolean>(`/search/captcha/sessions/${id}`)
}
