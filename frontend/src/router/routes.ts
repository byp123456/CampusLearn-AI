import type { RouteRecordRaw } from 'vue-router'

import type { Role } from '@/api/types'
import { ADMIN_ROLES } from '@/config/roles'
import MainLayout from '@/layouts/MainLayout.vue'

declare module 'vue-router' {
  interface RouteMeta {
    /** 需要登录 */
    requiresAuth?: boolean
    /** 仅游客可访问 */
    guestOnly?: boolean
    /** 允许的角色 */
    roles?: Role[]
    /** 浏览器标题 */
    title?: string
  }
}

/** 学生端下单/订单页允许的角色（契约 §15：STUDENT 为主，ADMIN 可管理查看）。 */
/** 下单/订单：所有登录角色均可（教师/运营也可作为学习者购买，D-L-17）。 */
const ORDER_ROLES: Role[] = ['STUDENT', 'TEACHER', 'OPERATOR', 'ADMIN']
/** AI 答疑入口（M2 T2.13：`/ai` 已接入真实答疑页）。 */
const AI_ROLES: Role[] = ['STUDENT', 'TEACHER', 'OPERATOR', 'ADMIN']
/** 学习模块（M1.7）：登录用户本人均可学习（含教师/运营/管理员本人）。 */
const LEARNING_ROLES: Role[] = ['STUDENT', 'TEACHER', 'OPERATOR', 'ADMIN']
/**
 * AI 运营（M3 T3.10，契约 §9 FAQ 与质量台）：仅 OPERATOR/ADMIN。
 *
 * 注意与课程管理 `ADMIN_ROLES`（含 TEACHER）不同：质量台/FAQ 是运营职责，教师不可见。
 */
const AI_ADMIN_ROLES: Role[] = ['OPERATOR', 'ADMIN']

/**
 * 路由表（F2 底座 + F3–F9 页面）。
 *
 * - 管理端路由均为 `requiresAuth + roles`，前端守卫只做体验层，权限以服务端 401/403 为准；
 * - `/admin` 重定向到课程管理（F8 已替换占位页）；
 * - `/ai` 已在 M2（T2.13）替换为真实答疑页（`AiChatView`，非流式 `POST /ai/chat`）。
 */
export const routes: RouteRecordRaw[] = [
  {
    path: '/',
    component: MainLayout,
    children: [
      { path: '', redirect: '/courses' },
      {
        path: 'courses',
        name: 'courses',
        component: () => import('@/views/course/CourseList.vue'),
        meta: { title: '课程中心' }
      },
      {
        path: 'courses/:id',
        name: 'course-detail',
        component: () => import('@/views/course/CourseDetail.vue'),
        meta: { title: '课程详情' }
      },
      {
        path: 'learning',
        name: 'learning',
        component: () => import('@/views/learning/LearningList.vue'),
        meta: { title: '我的学习', requiresAuth: true, roles: LEARNING_ROLES }
      },
      {
        path: 'learning/:courseId',
        name: 'learning-detail',
        component: () => import('@/views/learning/LearningDetail.vue'),
        meta: { title: '学习详情', requiresAuth: true, roles: LEARNING_ROLES }
      },
      {
        path: 'checkout/:courseId',
        name: 'checkout',
        component: () => import('@/views/order/Checkout.vue'),
        meta: { title: '确认下单', requiresAuth: true, roles: ORDER_ROLES }
      },
      {
        path: 'orders',
        name: 'orders',
        component: () => import('@/views/order/OrderList.vue'),
        meta: { title: '我的订单', requiresAuth: true, roles: ORDER_ROLES }
      },
      {
        path: 'orders/:id',
        name: 'order-detail',
        component: () => import('@/views/order/OrderDetail.vue'),
        meta: { title: '订单详情', requiresAuth: true, roles: ORDER_ROLES }
      },
      {
        path: 'me',
        name: 'profile',
        component: () => import('@/views/user/ProfileView.vue'),
        meta: { title: '个人资料', requiresAuth: true }
      },
      {
        path: 'ai',
        name: 'ai',
        component: () => import('@/views/ai/AiChatView.vue'),
        meta: { title: 'AI 答疑', requiresAuth: true, roles: AI_ROLES }
      },
      {
        path: 'admin',
        redirect: '/admin/courses',
        meta: { title: '管理端' }
      },
      {
        path: 'admin/courses',
        name: 'admin-courses',
        component: () => import('@/views/admin/course/AdminCourseList.vue'),
        meta: { title: '课程管理', requiresAuth: true, roles: ADMIN_ROLES }
      },
      {
        path: 'admin/courses/new',
        name: 'admin-course-new',
        component: () => import('@/views/admin/course/AdminCourseForm.vue'),
        meta: { title: '新建课程', requiresAuth: true, roles: ADMIN_ROLES }
      },
      {
        path: 'admin/courses/:id/edit',
        name: 'admin-course-edit',
        component: () => import('@/views/admin/course/AdminCourseForm.vue'),
        meta: { title: '编辑课程', requiresAuth: true, roles: ADMIN_ROLES }
      },
      {
        path: 'admin/courses/:courseId/students',
        name: 'admin-course-students',
        component: () => import('@/views/admin/course/AdminCourseStudents.vue'),
        meta: { title: '学生学习进度', requiresAuth: true, roles: ADMIN_ROLES }
      },
      {
        path: 'admin/users',
        name: 'admin-users',
        component: () => import('@/views/admin/user/AdminUserList.vue'),
        meta: { title: '用户管理', requiresAuth: true, roles: ['ADMIN'] }
      },
      {
        path: 'admin/orders',
        name: 'admin-orders',
        component: () => import('@/views/admin/order/AdminOrderList.vue'),
        meta: { title: '订单管理', requiresAuth: true, roles: ['ADMIN'] }
      },
      {
        path: 'admin/audit',
        name: 'admin-audit',
        component: () => import('@/views/admin/audit/AdminAuditLog.vue'),
        meta: { title: '审计日志', requiresAuth: true, roles: ['ADMIN'] }
      },
      {
        path: 'admin/ai/quality',
        name: 'admin-ai-quality',
        component: () => import('@/views/admin/ai/AdminAiQualityView.vue'),
        meta: { title: 'AI 质量台', requiresAuth: true, roles: AI_ADMIN_ROLES }
      },
      {
        path: 'admin/ai/faq',
        name: 'admin-ai-faq',
        component: () => import('@/views/admin/ai/AdminAiFaqView.vue'),
        meta: { title: 'FAQ 管理', requiresAuth: true, roles: AI_ADMIN_ROLES }
      }
    ]
  },
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/auth/LoginView.vue'),
    meta: { title: '登录', guestOnly: true }
  },
  {
    path: '/register',
    name: 'register',
    component: () => import('@/views/auth/RegisterView.vue'),
    meta: { title: '注册', guestOnly: true }
  },
  {
    path: '/403',
    name: 'forbidden',
    component: () => import('@/views/error/ForbiddenView.vue'),
    meta: { title: '无权限' }
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'not-found',
    component: () => import('@/views/error/NotFoundView.vue'),
    meta: { title: '页面不存在' }
  }
]

