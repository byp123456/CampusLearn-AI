import os from 'node:os'
import path from 'node:path'

/**
 * E2E 登录态文件位置：刻意放系统临时目录（不含 Token 入库/入仓），
 * 由 global-setup 生成、tests 复用；每次运行前重建。
 */
export const AUTH_DIR = path.join(os.tmpdir(), 'campuslearn-e2e-auth')
export const TEACHER_STATE = path.join(AUTH_DIR, 'teacher.json')
export const ADMIN_STATE = path.join(AUTH_DIR, 'admin.json')
