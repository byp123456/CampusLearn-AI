/**
 * 前端 API 类型定义 —— 字段与枚举严格对齐 `Implements.md` v1.1（冻结候选）：
 * §1.2/§1.3 统一响应、§3 认证与用户、§4 课程、§5 订单、§10 管理端、§13 审计、§17.3 枚举汇总。
 *
 * 约束：
 * - 金额一律整数「分」（`*Cent`），不在类型层使用浮点金额；
 * - 时间一律 ISO-8601 带偏移字符串，展示时由前端本地化（§1.9）；
 * - 本文件不引入任何运行时依赖，仅类型与枚举常量。
 */

// ---------------------------------------------------------------------------
// 通用
// ---------------------------------------------------------------------------

/** §1.3 字段级校验错误项。 */
export interface FieldErrorItem {
  /** 字段路径，如 `username`、`items[0].courseId` */
  field: string
  /** 可直接展示的失败原因 */
  reason: string
  /** 脱敏后的非法值；敏感字段不返回 */
  rejectedValue?: string
}

/** §1.2 统一成功响应 / §1.3 统一错误响应。 */
export interface ApiResponse<T> {
  /** 0 成功；非 0 业务错误码 */
  code: number
  /** 可直接展示的用户可读信息 */
  message: string
  /** 成功为业务数据；失败为 null */
  data: T
  /** 全链路追踪 ID */
  traceId: string
  /** 仅参数校验类错误返回 */
  errors?: FieldErrorItem[] | null
}

/** §1.5 分页响应。 */
export interface PageResult<T> {
  records: T[]
  page: number
  pageSize: number
  total: number
  totalPages: number
}

/** §1.5 分页请求上限（pageSize 1–100）。 */
export const PAGE_SIZE_MAX = 100
/** §1.5 深翻页限制：page * pageSize <= 10000。 */
export const PAGE_DEPTH_LIMIT = 10000

// ---------------------------------------------------------------------------
// 枚举（§17.3）
// ---------------------------------------------------------------------------

export const ROLES = ['GUEST', 'STUDENT', 'TEACHER', 'OPERATOR', 'ADMIN', 'INTERNAL'] as const
export type Role = (typeof ROLES)[number]

/**
 * 管理员可授予的角色（M1.6 `PATCH /admin/users/{userId}/role`）。
 *
 * `GUEST` 是未登录态、`INTERNAL` 是内部服务身份，均不可通过管理端授予。
 */
export const ASSIGNABLE_ROLES = ['STUDENT', 'TEACHER', 'OPERATOR', 'ADMIN'] as const
export type AssignableRole = (typeof ASSIGNABLE_ROLES)[number]

export const DIFFICULTIES = ['BEGINNER', 'INTERMEDIATE', 'ADVANCED'] as const
export type Difficulty = (typeof DIFFICULTIES)[number]

export const COURSE_STATUSES = ['DRAFT', 'ON_SHELF', 'OFF_SHELF'] as const
export type CourseStatus = (typeof COURSE_STATUSES)[number]

export const USER_STATUSES = ['ACTIVE', 'FROZEN', 'CANCELLED'] as const
export type UserStatus = (typeof USER_STATUSES)[number]

export const ORDER_STATUSES = [
  'PENDING_PAYMENT',
  'PAID',
  'CANCELLED',
  'EXPIRED',
  'REFUNDING',
  'REFUNDED'
] as const
export type OrderStatus = (typeof ORDER_STATUSES)[number]

export const COURSE_SORTS = ['hot', 'new', 'price_asc', 'price_desc'] as const
/** §4.1 `sort` 白名单。 */
export type CourseSort = (typeof COURSE_SORTS)[number]

// ---------------------------------------------------------------------------
// 认证与用户（§3）
// ---------------------------------------------------------------------------

/** §3.2 登录响应中的 `user` 精简结构。 */
export interface AuthUser {
  userId: number
  nickname: string
  role: Role
}

/** §3.2 登录请求。 */
export interface LoginRequest {
  /** 用户名或邮箱 */
  account: string
  password: string
}

/** §3.2 登录响应。 */
export interface LoginResult {
  token: string
  /** 会话有效期（秒），契约示例为 7200 */
  expiresIn: number
  user: AuthUser
}

/** §3.1 注册请求。 */
export interface RegisterRequest {
  /** 4–32 位，`^[a-zA-Z0-9_]+$`，唯一 */
  username: string
  email: string
  /** 8–64 位，含大小写 + 数字 */
  password: string
  /** ≤32，默认取 username */
  nickname?: string
  /** ≤64 */
  major?: string
  /** ≤10，每个 ≤16 */
  interestTags?: string[]
}

/** §3.4 当前用户 VO（敏感字段已脱敏）。 */
export interface UserProfile {
  userId: number
  username: string
  nickname: string
  avatarUrl?: string | null
  /** 脱敏，如 `al***@example.com` */
  email?: string
  /** 脱敏，如 `138****5678` */
  phone?: string
  role: Role
  major?: string | null
  interestTags?: string[] | null
  status: UserStatus
  updatedAt?: string
  /** 乐观锁版本（更新资料时回传） */
  version?: number
}

/**
 * §3.5 更新资料请求（M1.6 扩展：用户名/邮箱/密码修改）。
 *
 * - 修改 `username` / `email` / `newPassword` 时必须同时提供 `currentPassword`，
 *   校验失败返回 401（2001 当前密码错误）；
 * - 用户名重复 / 邮箱重复返回 400（4001）；
 * - 修改密码成功后服务端吊销全部会话，前端需清理本地会话并跳转登录页；
 * - 响应 `data` 为脱敏后的用户 VO，`email` 不可直接回填表单（含 `*`）。
 */
export interface UpdateProfileRequest {
  /** ≤32 */
  nickname?: string
  /** ≤512，先通过 `POST /files`（bizType=AVATAR）上传得到 URL */
  avatarUrl?: string
  /** ≤64 */
  major?: string
  /** ≤10 个，每个 ≤16 */
  interestTags?: string[]
  /** 4–32 位，`^[a-zA-Z0-9_]{4,32}$`；修改需 currentPassword */
  username?: string
  /** ≤128，邮箱格式；修改需 currentPassword */
  email?: string
  /** ≤64；修改用户名/邮箱/密码时必填 */
  currentPassword?: string
  /** 8–64 位，含大小写字母 + 数字；成功后全部会话失效 */
  newPassword?: string
  /** 乐观锁；冲突返回 5001 */
  version?: number
}

// ---------------------------------------------------------------------------
// 文件上传（M1.6，§17.5 扩展）
// ---------------------------------------------------------------------------

/** 文件业务类型：头像 / 课程封面 / 课程预览文档 / 课程视频（M1.8）。 */
export const FILE_BIZ_TYPES = ['AVATAR', 'COURSE_COVER', 'COURSE_DOC', 'COURSE_VIDEO'] as const
export type FileBizType = (typeof FILE_BIZ_TYPES)[number]

/**
 * `POST /api/v1/files` 响应（M1.6 已实现）。
 *
 * 权限：`AVATAR` 任意登录用户；`COURSE_COVER`/`COURSE_DOC` 仅 TEACHER/OPERATOR/ADMIN。
 * 限制：图片 jpg/jpeg/png/webp/gif ≤5MB；文档 pdf/md/docx/pptx/txt ≤20MB。
 * `url` 为 HTTPS 公开直链（Bucket 公共读）。
 */
export interface FileVO {
  fileId: number
  fileKey: string
  url: string
  originalName: string
  contentType: string
  sizeBytes: number
  bizType: FileBizType | string
}

// ---------------------------------------------------------------------------
// 课程（§4）
// ---------------------------------------------------------------------------

/** §4.1 课程列表 Query。 */
export interface CourseListParams {
  page: number
  pageSize: number
  category?: string
  major?: string
  /** 逗号分隔标签 */
  tags?: string
  difficulty?: Difficulty
  /** 单位：分 */
  minPrice?: number
  /** 单位：分 */
  maxPrice?: number
  sort?: CourseSort
  /** ≤64 */
  keyword?: string
}

/** §4.1 课程摘要（列表项）。 */
export interface CourseSummary {
  courseId: number
  title: string
  coverUrl?: string | null
  teacherName?: string | null
  category: string
  major?: string | null
  tags?: string[] | null
  difficulty: Difficulty
  /** 单位：分 */
  priceCent: number
  studentCount: number
  status: CourseStatus
}

/**
 * §4.2 课程章节（M1.8 扩展 `videoUrl`/`freePreview`）。
 *
 * `videoUrl` 为课时视频公开直链（先 `POST /files` bizType=COURSE_VIDEO 上传）；
 * `freePreview=true` 表示免费试看，游客/未开通学生可播放。
 */
export interface CourseChapter {
  chapterId: number
  title: string
  sortOrder?: number
  videoUrl?: string | null
  freePreview?: boolean
}

/** §4.2 课程详情中的教师信息（契约未列明子字段，按可选处理）。 */
export interface CourseTeacher {
  teacherId?: number
  nickname?: string
  avatarUrl?: string | null
}

/** §4.2 课程详情中的知识库文档摘要（契约未列明子字段，按可选处理）。 */
export interface DocumentSummary {
  documentCount?: number
  chunkCount?: number
  updatedAt?: string
}

/** §4.2 课程详情。 */
export interface CourseDetail extends CourseSummary {
  description?: string | null
  /** 授课教师 ID（后端 `CourseDetailVO.teacherId`） */
  teacherId?: number
  teacher?: CourseTeacher | null
  chapters?: CourseChapter[] | null
  documentSummary?: DocumentSummary | null
  createdAt?: string
  updatedAt?: string
  /**
   * 乐观锁版本。后端 `CourseDetailVO` 目前未返回该字段（M1 遗留），
   * 编辑页按 `version ?? 0` 兜底，冲突由服务端 5001 裁决。
   */
  version?: number
}

/** §4.3 创建课程请求（F8 使用）。 */
export interface CreateCourseRequest {
  title: string
  description?: string
  coverUrl?: string
  category: string
  major?: string
  tags?: string[]
  difficulty: Difficulty
  /** 0 – 10_000_000 */
  priceCent: number
  status?: Extract<CourseStatus, 'DRAFT' | 'ON_SHELF'>
}

/**
 * §4.4 更新课程请求（F8 使用）。
 *
 * 后端 `CourseUpdateRequest.version` 为 `@NotNull`，乐观锁插件按 `WHERE version = ?` 更新，
 * 冲突返回 5001（§1.6/§4.4）。
 */
export interface UpdateCourseRequest extends CreateCourseRequest {
  version: number
}

/**
 * §4.5 上下架/强制下架请求（F8 使用）。
 *
 * 后端 `CourseStatusRequest`：`confirm` 为 `@NotNull`；目标状态为 `OFF_SHELF`（强制下架）
 * 时必须 `confirm=true`，否则返回 1001。
 */
export interface CourseStatusUpdateRequest {
  status: CourseStatus
  /** ≤200 */
  reason?: string
  confirm: boolean
}

/**
 * 教师/运营/管理员课程管理列表 Query。
 *
 * 后端 `GET /api/v1/courses/manage`（契约未定义，D-M1-12 扩展）：
 * 教师仅返回本人课程，OPERATOR/ADMIN 返回全部；含 DRAFT/OFF_SHELF。
 */
export interface ManagedCourseListParams {
  /** 标题模糊匹配，≤64 */
  keyword?: string
  status?: CourseStatus
  page: number
  pageSize: number
}

/**
 * 课程预览文档（M1.6 `GET /api/v1/courses/{courseId}/documents`）。
 *
 * 必须先通过 `POST /api/v1/files`（bizType=COURSE_DOC）上传得到 `fileId`，
 * 再调用 `POST /courses/{courseId}/documents` 绑定。`url` 为公开直链，
 * PDF / 文本可直接在浏览器预览，docx/pptx 需下载后查看。
 */
export interface CourseDocumentVO {
  documentId: number
  fileId: number
  title: string
  url: string
  contentType: string
  sizeBytes: number
  sortOrder: number
  /** M1.8：免费试看；游客/未开通学生仅能看到 `true` 的文档 */
  freePreview?: boolean
}

/** 添加课程预览文档请求（M1.6；M1.8 新增 `freePreview`）。 */
export interface CreateCourseDocumentRequest {
  fileId: number
  /** 1–128 */
  title: string
  /** ≥0，默认 0 */
  sortOrder?: number
  /** 免费试看（默认 false）；游客/未开通学生仅可见试看文档 */
  freePreview?: boolean
}

// ---------------------------------------------------------------------------
// 教师端章节管理（M1.8，Implements.md §19 学习管理扩展 D-L-12）
// ---------------------------------------------------------------------------

/**
 * 章节管理 VO（`GET /api/v1/courses/{courseId}/chapters/manage`）。
 *
 * 权限：TEACHER 本人课程 / OPERATOR / ADMIN。删除为软删除（`deleted`/`deletedAt`），
 * 课程已有学习者时需 `force=true` 二次确认，学习进度保留。
 */
export interface ChapterAdminVO {
  chapterId: number
  title: string
  sortOrder: number
  /** 课时视频公开直链（bizType=COURSE_VIDEO 上传后回填） */
  videoUrl?: string | null
  /** 免费试看 */
  freePreview: boolean
  deleted: boolean
  deletedAt?: string | null
}

/** 新增章节请求（title 必填，其余可选）。 */
export interface ChapterCreateRequest {
  /** 必填，≤128 */
  title: string
  /** ≥0；缺省由服务端追加到末尾 */
  sortOrder?: number
  /** 视频直链 */
  videoUrl?: string
  /** 免费试看，默认 false */
  freePreview?: boolean
}

/** 更新章节请求（均可选，缺省字段不修改）。 */
export interface ChapterUpdateRequest {
  /** ≤128 */
  title?: string
  /** ≥0 */
  sortOrder?: number
  videoUrl?: string
  freePreview?: boolean
}

/** 章节排序请求：`chapterIds` 为全量顺序（必须与课程现有章节一致）。 */
export interface ChapterReorderRequest {
  chapterIds: number[]
}

// ---------------------------------------------------------------------------
// 教师端销售统计（M1.8，D-L-14）
// ---------------------------------------------------------------------------

/** 课程销售统计（`GET /api/v1/courses/{courseId}/sales/stats`）。 */
export interface CourseSalesStats {
  courseId: number
  /** 已支付订单数 */
  paidOrderCount: number
  /** 已支付金额（分） */
  paidAmountCent: number
  /** 退款订单数 */
  refundedOrderCount: number
}

// ---------------------------------------------------------------------------
// 订单（§5，F6/F7）
// ---------------------------------------------------------------------------

/** §5.1 下单时的课程快照（冻结，不可变）。 */
export interface CourseSnapshot {
  title: string
  priceCent: number
}

/** §5.1 创建订单请求。 */
export interface CreateOrderRequest {
  courseId: number
  /** 本期不做优惠，保留契约占位 */
  couponId?: number
  /** ≤200 */
  remark?: string
}

/** §5.2 我的订单列表项（后端 `OrderSummaryVO`）。 */
export interface OrderSummary {
  orderId: number
  orderNo: string
  courseId: number
  /** 以订单快照冻结的课程标题（`courseTitle`） */
  courseTitle?: string | null
  amountCent: number
  status: OrderStatus
  createdAt: string
}

/** §5.3 支付信息（后端 `PaymentVO`）。 */
export interface OrderPayment {
  paymentNo: string
  amountCent: number
  /** 支付状态（`SUCCESS` 等，后端 PaymentStatus 枚举名，契约未冻结为前端枚举） */
  status: string
  paidAt?: string | null
}

/**
 * §5.3 状态机时间线项（后端 `OrderTimelineVO`）。
 *
 * 后端返回「fromStatus → toStatus」迁移记录（含操作人与原因），非单点状态。
 */
export interface OrderTimelineItem {
  fromStatus?: OrderStatus | null
  toStatus: OrderStatus
  reason?: string | null
  /** 操作人；系统任务（如超时关单）为 null */
  operatorId?: number | null
  createdAt: string
}

/**
 * §5.3 订单详情（后端 `OrderDetailVO`）。
 *
 * `POST /api/v1/orders` 的 201 响应同样返回该结构（下单后可直接跳详情）。
 */
export interface OrderDetail {
  orderId: number
  orderNo: string
  userId: number
  courseId: number
  courseSnapshot?: CourseSnapshot | null
  amountCent: number
  status: OrderStatus
  expireAt?: string | null
  paidAt?: string | null
  cancelledAt?: string | null
  cancelReason?: string | null
  createdAt: string
  payment?: OrderPayment | null
  timeline?: OrderTimelineItem[] | null
}

/** §5.2 订单列表 Query。 */
export interface OrderListParams {
  page: number
  pageSize: number
  status?: OrderStatus
}

/** §5.4 取消订单请求（`reason` ≤200）。 */
export interface CancelOrderRequest {
  reason?: string
}

// ---------------------------------------------------------------------------
// 管理端（§10、§13，F8/F9 使用，本段仅类型占位）
// ---------------------------------------------------------------------------

/** §10.1 用户管理 Query。 */
export interface AdminUserListParams {
  keyword?: string
  role?: Role
  status?: UserStatus
  page: number
  pageSize: number
}

/** §10.1 用户管理列表项（后端 `UserVO`，已脱敏）。 */
export interface AdminUserSummary {
  userId: number
  username: string
  nickname: string
  avatarUrl?: string | null
  /** 脱敏，如 `al***@example.com` */
  email?: string | null
  /** 脱敏，如 `138****5678` */
  phone?: string | null
  role: Role
  status: UserStatus
  major?: string | null
  interestTags?: string[] | null
  updatedAt?: string | null
}

/** §3.6 冻结/解冻/注销用户请求（后端 `AdminUserStatusRequest`）。 */
export interface UserStatusUpdateRequest {
  status: UserStatus
  /** ≤200 */
  reason?: string
  /** 后端 `@NotNull`：冻结/注销必须为 true（解冻同样要求显式传值） */
  confirm: boolean
}

/**
 * 管理员修改用户角色请求（M1.6 `PATCH /admin/users/{userId}/role`）。
 *
 * - 后端 `AdminUserRoleRequest`：`confirm` 为 `@NotNull`，必须显式传 true；
 * - 不能修改自己的角色（403/2002）；变更成功即吊销目标用户全部会话；
 * - 角色未变化时幂等返回 200（不写审计）。
 */
export interface AdminUserRoleRequest {
  role: AssignableRole
  /** ≤200，写入审计 */
  reason?: string
  confirm: boolean
}

/**
 * §10.2 管理端订单 Query。
 *
 * 后端 `AdminOrderController#list` 仅实现 `userId`/`courseId`/`status`/分页；
 * 契约中的 `from`/`to` 尚未实现，前端不提供该筛选（避免无效参数）。
 */
export interface AdminOrderListParams {
  userId?: number
  courseId?: number
  status?: OrderStatus
  page: number
  pageSize: number
}

/** §5.6 退款请求（后端 `RefundRequest`，二次确认必填）。 */
export interface RefundRequest {
  /** 1 ≤ amountCent ≤ 订单金额 */
  amountCent: number
  /** ≤200 */
  reason?: string
  confirm: boolean
}

/** §13 审计日志结构。 */
export interface AuditLogItem {
  auditId: number
  actorId: number
  actorRole: Role
  action: string
  targetType: string
  targetId: string
  beforeHash?: string | null
  afterHash?: string | null
  result: 'SUCCESS' | 'FAILED'
  ip?: string
  userAgent?: string
  traceId?: string
  createdAt: string
}

/**
 * §10.3 审计日志 Query。
 *
 * 注意：后端审计查询接口尚未注册（M1 遗留，计划本周提供）；
 * 前端按契约 Query 形状预留，页面在接口不可用时展示「未就绪」空态。
 */
export interface AuditLogListParams {
  actorId?: number
  action?: string
  targetType?: string
  from?: string
  to?: string
  page: number
  pageSize: number
}

// ---------------------------------------------------------------------------
// 学习模块（M1.7，Implements.md §19 / docs/openapi/learning-v1.2-draft.yaml）
// ---------------------------------------------------------------------------

/** §19 学习状态枚举（章节与课程共用；只前进不后退）。 */
export const LEARNING_STATUSES = ['NOT_STARTED', 'IN_PROGRESS', 'COMPLETED'] as const
export type LearningStatus = (typeof LEARNING_STATUSES)[number]

/** 「我的学习」列表状态筛选（`ALL` 表示不筛选，默认值）。 */
export const LEARNING_STATUS_FILTERS = ['ALL', 'NOT_STARTED', 'IN_PROGRESS', 'COMPLETED'] as const
export type LearningStatusFilter = (typeof LEARNING_STATUS_FILTERS)[number]

/** §19.6 学习记录类型。 */
export const LEARNING_RECORD_TYPES = ['START', 'PROGRESS', 'COMPLETE'] as const
export type LearningRecordType = (typeof LEARNING_RECORD_TYPES)[number]

/** §19.2 学习权来源：免费课 / 已支付订单。 */
export const ENTITLEMENT_SOURCES = ['FREE', 'PURCHASE'] as const
export type EntitlementSource = (typeof ENTITLEMENT_SOURCES)[number]

/** §19.2 学习档案（选课/开通学习的响应）。 */
export interface LearningEnrollment {
  enrollmentId: number
  courseId: number
  courseTitle: string
  entitlementSource: EntitlementSource
  totalChapters: number
  status: LearningStatus
  progressPercent: number
  enrolledAt: string
}

/** §19.4 章节级进度（学习详情 `chapters[]` 元素；M1.8 新增 `videoUrl`/`freePreview`）。 */
export interface LearningChapterProgress {
  chapterId: number
  title: string
  sortOrder: number
  progressPercent: number
  status: LearningStatus
  lastPositionSec: number
  lastStudiedAt?: string | null
  completedAt?: string | null
  /** M1.8：课时视频公开直链 */
  videoUrl?: string | null
  /** M1.8：免费试看 */
  freePreview?: boolean
}

/** §19.3 我的学习列表项。 */
export interface LearningCourseSummary {
  courseId: number
  title: string
  coverUrl?: string | null
  totalChapters: number
  completedChapters: number
  progressPercent: number
  status: LearningStatus
  lastChapterId?: number | null
  lastChapterTitle?: string | null
  lastStudiedAt?: string | null
  enrolledAt: string
  completedAt?: string | null
}

/** §19.4 学习详情：课程级进度 + 章节目录/逐章进度。 */
export interface LearningCourseDetail {
  courseId: number
  title: string
  coverUrl?: string | null
  totalChapters: number
  completedChapters: number
  progressPercent: number
  status: LearningStatus
  lastChapterId?: number | null
  lastStudiedAt?: string | null
  completedAt?: string | null
  chapters: LearningChapterProgress[]
}

/** §19.3 我的学习列表 Query。 */
export interface LearningCourseListParams {
  page: number
  pageSize: number
  /** 默认 / 不传表示 ALL */
  status?: LearningStatusFilter
}

/** §19.6 学习记录。 */
export interface LearningRecord {
  recordId: number
  chapterId: number
  chapterTitle?: string | null
  recordType: LearningRecordType
  progressPercent: number
  durationSec: number
  clientTs?: string | null
  createdAt: string
}

/** §19.6 学习记录 Query。 */
export interface LearningRecordListParams {
  page: number
  pageSize: number
  recordType?: LearningRecordType
}

/** §19.5 上报章节进度请求体。 */
export interface LearningProgressRequest {
  /** 必填 0–100；服务端只取 `max(旧, 新)` */
  progressPercent: number
  /** ≥0；播放/阅读位置（后写覆盖） */
  positionSec?: number
  /** 0–3600；本次增量学习秒数 */
  durationSec?: number
  /** ≤64；学习记录去重键（同一 eventId 只落一条记录） */
  eventId?: string
  /** ISO-8601；仅记录/诊断，服务端以接收时间为准 */
  clientTs?: string
}

/** §19.5 上报进度响应中的章节快照（仅服务端关心的字段）。 */
export interface LearningProgressChapterSnapshot {
  chapterId: number
  progressPercent: number
  status: LearningStatus
  lastPositionSec: number
  lastStudiedAt?: string | null
  completedAt?: string | null
}

/** §19.5 上报进度响应中的课程快照。 */
export interface LearningProgressCourseSnapshot {
  courseId: number
  completedChapters: number
  totalChapters: number
  progressPercent: number
  status: LearningStatus
  completedAt?: string | null
}

/** §19.5 上报章节进度响应。 */
export interface LearningProgressResult {
  chapter: LearningProgressChapterSnapshot
  course: LearningProgressCourseSnapshot
}

/** §19.7 继续学习（P1）：无学习记录时接口 `data` 为 null。 */
export interface ContinueLearningItem {
  courseId: number
  title: string
  coverUrl?: string | null
  chapterId: number
  chapterTitle: string
  chapterProgressPercent: number
  courseProgressPercent: number
  lastStudiedAt?: string | null
}

/** §19.8 课程学习概览（P1，教师本人/OPERATOR/ADMIN）。 */
export interface CourseLearningOverview {
  courseId: number
  learnerCount: number
  completedLearnerCount: number
  completionRatePercent: number
  averageProgressPercent: number
  last7dActiveLearnerCount: number
}

/** M1.8 学生学习进度列表 Query（教师本人/OPERATOR/ADMIN）。 */
export interface StudentProgressListParams {
  /** 默认 / 不传表示 ALL */
  status?: LearningStatusFilter
  page: number
  pageSize: number
}

/**
 * M1.8 学生学习进度列表项（`GET /courses/{courseId}/learning/students`）。
 *
 * 只读聚合视图：教师/运营/管理员查看课程学习者进度，不返回任何学习记录明细。
 */
export interface StudentProgress {
  userId: number
  nickname: string
  status: LearningStatus
  progressPercent: number
  completedChapters: number
  totalChapters: number
  lastStudiedAt?: string | null
  enrolledAt?: string | null
}
