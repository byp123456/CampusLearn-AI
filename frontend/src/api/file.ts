import { apiRequest } from './http'
import type { FileBizType, FileVO } from './types'

/**
 * 文件上传（M1.6 `POST /api/v1/files`，multipart/form-data，需登录）。
 *
 * - 字段：`file`（二进制）+ `bizType`（AVATAR / COURSE_COVER / COURSE_DOC）；
 * - 权限：AVATAR 任意登录用户；课程封面/文档仅 TEACHER/OPERATOR/ADMIN（403 2002）；
 * - 限制：图片 ≤5MB、文档 ≤20MB（前端先行校验，服务端二次校验）；
 * - 返回 `FileVO`，`url` 为 HTTPS 公开直链，可直接用于头像/封面/文档预览。
 */

/** 上传请求超时：文档最大 20MB，15s 默认超时不够（与普通 JSON 请求区分）。 */
export const FILE_UPLOAD_TIMEOUT_MS = 60_000

export interface UploadFileOptions {
  /** 上传进度回调（0–100），用于进度条展示。 */
  onProgress?: (percent: number) => void
}

/** 上传单个文件并返回服务端 `FileVO`。 */
export function uploadFile(
  file: File,
  bizType: FileBizType,
  options: UploadFileOptions = {}
): Promise<FileVO> {
  const form = new FormData()
  form.append('file', file)
  form.append('bizType', bizType)

  return apiRequest<FileVO>({
    url: '/files',
    method: 'POST',
    // 不手动设置 Content-Type：交给浏览器/axios 生成 multipart boundary。
    data: form,
    timeout: FILE_UPLOAD_TIMEOUT_MS,
    onUploadProgress: (event) => {
      if (!options.onProgress) {
        return
      }
      const total = typeof event.total === 'number' && event.total > 0 ? event.total : file.size
      if (!total || total <= 0) {
        options.onProgress(0)
        return
      }
      const percent = Math.min(100, Math.max(0, Math.round((event.loaded / total) * 100)))
      options.onProgress(percent)
    }
  })
}
