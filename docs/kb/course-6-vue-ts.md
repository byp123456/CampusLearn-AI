# Web 前端入门：Vue 3 + TypeScript · 知识库讲义

> 文档定位：CampusLearn AI demo 知识库语料，对应课程 `courseId=6`《Web 前端入门：Vue 3 + TypeScript》。
> 覆盖种子课程章节：Vue 3 组合式 API、组件与路由、Pinia 状态管理、与后端接口联调；补充 TypeScript 类型实践。
> 技术基线示例：Vue 3.5.x + TypeScript 5.x + Vite + Vue Router 4.x + Pinia 2.x + Axios（版本以项目 `frontend/package.json` 为准）。本文仅技术知识，不含价格、退款、更新、就业等产品承诺。

## 1. Vue 3 组合式 API
本节介绍 Vue 3 应用创建、响应式基础、计算属性/侦听器与生命周期。

### 1.1 创建应用与单文件组件

Vue 3 通过 `createApp(RootComponent).mount('#app')` 创建应用；单文件组件（SFC）把模板 `<template>`、逻辑 `<script setup>`、样式 `<style scoped>` 写在一个 `.vue` 文件中，由 Vite 的 `@vitejs/plugin-vue` 编译。`<script setup>` 是编译期语法糖：顶层声明的变量、函数、import 直接在模板中可用，组件自动注册，比 `setup()` 返回对象更简洁。模板常用语法包括插值 `{{ }}`、`v-if/v-for`、`v-bind`（简写 `:`）、`v-on`（简写 `@`）、`v-model`；`v-for` 必须提供稳定唯一的 `key` 帮助 Diff 复用。

### 1.2 响应式基础：ref、reactive 与解构陷阱

Vue 3 用 `Proxy` 实现响应式。`ref(x)` 包装基本类型或对象，读写需 `.value`（模板中自动解包）；`reactive(obj)` 返回对象代理，适合复杂对象。关键陷阱：直接解构 `reactive` 对象会丢失响应性，因为解构拿到的是普通值，应使用 `toRefs()`/`toRef()` 保持引用；`ref` 在模板中自动解包，但在 JS 中必须 `.value`；替换整个 `reactive` 引用会失去响应性，而 `ref` 可以整体替换。性能敏感的大对象可用 `shallowRef`/`shallowReactive` 只追踪第一层，避免深层代理开销。

### 1.3 计算属性与侦听器

`computed` 根据依赖自动缓存，依赖不变时重复读取不会重新计算，适合派生状态（如过滤后的列表、总价）；`watch` 用于"状态变化后执行副作用"（请求、埋点、本地存储），可指定数据源、`immediate`、`deep`，返回的停止函数可用于清理；`watchEffect` 自动收集依赖并立即执行，适合依赖不固定的场景。选择原则：能推导出来的值用 `computed`，需要副作用（异步、外部写入）用 `watch`。注意 `computed` 里不要做异步请求或有副作用操作，且不要与 `watch` 互相依赖形成死循环。

### 1.4 生命周期与组合式函数

组合式 API 中生命周期钩子以 `onXxx` 形式在 `setup` 作用域内注册：`onBeforeMount`/`onMounted`（DOM 已挂载，适合初始化图表、请求）、`onBeforeUpdate`/`onUpdated`、`onBeforeUnmount`/`onUnmounted`（清理定时器、事件监听、取消请求）。组合式函数（composable）是把"可复用的响应式逻辑"抽成 `useXxx()` 函数，内部可使用 `ref`、`computed`、生命周期钩子，并返回响应式状态与方法；这是 Vue 3 复用逻辑的首选方式，替代了 Vue 2 的 mixin（命名冲突、来源不清晰）。

## 2. 组件与路由
本节介绍组件通信、Vue Router 基础与导航守卫、组件设计原则。

### 2.1 组件通信

常见通信方式：父传子用 `props`（只读，子组件不能直接修改，需通过事件通知父级）；子传父用 `emits` 事件；`v-model` 是 `props + emit` 的语法糖（默认 `modelValue` + `update:modelValue`，Vue 3.4+ 可用 `defineModel`）；跨层级用 `provide/inject`（注意注入默认值与响应性）；复杂场景用全局状态 Pinia。`v-for` 中的 `key` 要用业务唯一 ID，避免用数组下标导致复用错乱；组件上使用 `ref` 可获取子组件暴露的方法（`defineExpose`）。

### 2.2 Vue Router 基础与导航守卫

Vue Router 4 通过 `createRouter({ history: createWebHistory(), routes })` 创建路由器，`app.use(router)` 注册；路由出口 `<router-view>`，跳转 `<router-link>` 或 `router.push`。路由支持动态参数（`/courses/:id`，通过 `useRoute().params` 获取）、嵌套路由（`children` + 子级 `router-view`）、重定向与别名、404 通配路由。导航守卫用于权限与流程控制：全局 `beforeEach`/`afterEach`、路由独享 `beforeEnter`、组件内 `onBeforeRouteLeave`；守卫里常见坑是忘记调用 `next()`（或新写法中返回 `false`/路由地址）导致导航挂起。页面组件建议用动态 `import()` 懒加载，减小首屏体积。

### 2.3 组件设计原则

组件应单一职责、可复用、可测试：先按页面/区块拆分，再抽取通用组件（按钮、表单、弹窗）；props 设计要明确类型与默认值，事件命名用 `kebab-case` 或 `update:xxx` 约定；避免在子组件里直接改父级状态，保持单向数据流。列表渲染要避免"index 作为 key"与"在 v-if 中混用 v-for"；大列表可考虑虚拟滚动。组件的状态应尽量本地化，只有跨页面共享的状态才放进 Pinia，防止全局状态膨胀。

## 3. Pinia 状态管理
本节介绍 Pinia 的适用场景、store 定义与状态使用规范。

### 3.1 为什么使用 Pinia

Pinia 是 Vue 官方推荐的状态管理库：基于组合式 API 设计、TypeScript 类型推断友好、支持多个独立 store、支持 devtools 调试与热更新；相比 Vuex 4，它没有 mutations（直接改 state 或用 action），模块化更自然，不再需要 `namespaced`。适用场景：登录用户信息、购物车、跨页面筛选条件、全局配置等需要多个组件共享且生命周期长于组件的状态。组件内部的临时状态不应放进 store，避免"全局状态滥用"。

### 3.2 Store 定义与使用

`defineStore(id, setup)` 定义 store，setup 函数内用 `ref` 定义 state、`computed` 定义 getters、普通函数定义 actions，返回需要的状态与方法即成为 store。组件中 `const store = useStore()` 获取实例；解构 state/getters 会丢失响应性，需用 `storeToRefs(store)` 保留响应式引用（actions 可直接解构）。action 内可执行异步请求，但要注意并发与错误处理；批量修改可用 `$patch`。store 的命名要体现领域（如 `useAuthStore`、`useCartStore`），避免创建过大的"万能 store"。

### 3.3 状态使用规范与持久化

规范建议：state 只放"需要跨组件共享的源状态"，派生数据用 getter/computed 计算；action 内聚业务逻辑，组件只调用 action 不直接改 state（便于追踪）；异步 action 要处理 loading、错误与竞态（旧请求覆盖新结果）；需要持久化的少量状态（如 token、主题）可用 pinia 持久化插件或手动存 localStorage，但不要把敏感信息（完整令牌、密码）长期存本地。调试时借助 Vue Devtools 查看 state 变化时间线，配合 `store.$subscribe` 做审计或日志。

## 4. TypeScript 类型实践
本节介绍 TypeScript 基础类型、组件 props/emits 类型与接口数据建模。

### 4.1 基础类型与类型安全

TypeScript 在 JavaScript 基础上提供静态类型检查：常用 `interface`/`type` 描述对象与联合类型，`generic` 复用类型，`union`/`intersection` 组合类型，`typeof`/`keyof`/`in` 做类型收窄。工程建议开启 `strict`（含 `strictNullChecks`、`noImplicitAny`），避免使用 `any`（会关闭检查），未知类型用 `unknown` 再收窄；给函数参数、返回值、接口响应显式标注类型，让编辑器与 CI 的 `vue-tsc --noEmit` 提前发现问题。

### 4.2 组件 props 与 emits 的类型

`<script setup lang="ts">` 中用类型声明 props：`const props = defineProps<{ courseId: number; title?: string }>()`，配合 `withDefaults` 设置默认值；事件用 `const emit = defineEmits<{ (e: 'update:modelValue', v: string): void; (e: 'submit'): void }>()` 声明，模板中 `emit('update:modelValue', val)` 会获得类型校验。Vue 3.4+ 的 `defineModel` 可简化双向绑定。类型声明让父组件传参错误在编译期暴露，也能让 IDE 自动补全，降低联调成本。

### 4.3 接口数据建模与 Axios 泛型

后端接口建议定义 DTO 接口（如 `ApiResponse<T>`、`CourseVO`、`PageResult<T>`），请求函数泛型化：`function getCourses(params: CourseQuery): Promise<ApiResponse<PageResult<CourseVO>>>`。注意区分"接口返回结构"与"页面展示模型"，必要时做字段映射，不要直接把后端原始结构散落到组件中；对可能为空的字段用可选类型并显式处理 `null/undefined`；枚举值用联合字面量类型（`'DRAFT' | 'ON_SHELF'`）比字符串常量更安全。

## 5. 与后端接口联调
本节介绍 Axios 封装、跨域代理与环境变量、联调排错清单。

### 5.1 HTTP 封装与拦截器

推荐用 Axios 创建实例：配置 `baseURL`（如 `/api`）、`timeout`、默认请求头；请求拦截器统一注入 token（`Authorization: Bearer ...`），响应拦截器统一处理业务码与错误（如 `code !== 0` 转成 reject、401 触发重新登录、403 提示无权限）。错误处理要区分网络错误、HTTP 状态码错误与业务错误；组件内用 `try/catch` 或封装后的错误提示。请求取消可用 `AbortController`，避免组件卸载后 setState 警告与竞态。

### 5.2 跨域、代理与环境变量

开发环境前端（如 `http://localhost:5173`）与后端（如 `http://localhost:8080`）不同源会触发 CORS 限制；Vite 可在 `vite.config.ts` 配置 `server.proxy`，把 `/api` 代理到后端，浏览器只看到同源请求。生产环境通常由 Nginx 或网关做反向代理，前后端同域部署，或后端配置正确的 CORS 响应头（`Access-Control-Allow-Origin`、允许的方法与头、预检请求处理）。环境相关配置用 `.env` 文件与 `import.meta.env.VITE_*` 变量区分开发/生产，禁止把密钥写进前端代码（前端代码对用户可见，密钥必须放后端）。

### 5.3 联调排错清单

联调常见问题与排查：① 401：token 未带、过期或格式错误，检查请求头与登录态；② 403：接口权限/角色不匹配，检查路由守卫与后端鉴权；③ 404：路径、方法或代理配置错误，用浏览器 Network 面板核对完整 URL；④ 500：看后端日志与 traceId，前端只展示统一错误文案；⑤ CORS：检查预检 OPTIONS 是否通过、代理是否生效；⑥ 数据结构不一致：对照接口文档/OpenAPI，检查字段名与嵌套层级；⑦ 偶发问题：检查竞态、缓存与重复请求。建议联调前先通过 Swagger/接口工具验证后端，再接入前端页面。

## 6. 常见误区

| 误区 | 正确认识 |
| --- | --- |
| 解构 reactive 对象没问题 | 解构会丢失响应性，应使用 toRefs/toRef |
| 所有状态都放进 Pinia | 只有跨组件共享的长期状态才需要全局 store |
| computed 里做异步请求 | computed 应保持纯函数，异步用 watch/action |
| `v-for` 用 index 当 key 也可以 | 列表增删排序时会导致复用错乱，应用唯一 ID |
| 前端能存密钥 | 前端代码对用户可见，密钥必须放后端，前端只存短期令牌 |

## 7. 小结

- Vue 3 以组合式 API 为核心：`ref`/`reactive` 提供响应式，`computed` 派生状态，`watch` 处理副作用，`onMounted` 等管理生命周期。
- 组件通信遵循单向数据流：props 下行、emit 上行、v-model 双向绑定、provide/inject 跨层级、Pinia 管全局。
- Vue Router 负责页面与权限导航，注意动态参数、嵌套路由、导航守卫与懒加载。
- Pinia 用 setup store 管理跨组件状态，解构要用 `storeToRefs`，异步 action 要处理竞态与错误。
- TypeScript 开启 strict、避免 any，用泛型与类型声明约束 props/emits/API 返回，提升联调效率。
- 联调先封装 Axios 实例与拦截器，开发用 Vite 代理解决跨域，按 401/403/404/500 分类排查。
