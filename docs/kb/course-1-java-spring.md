# Java 后端实战：Spring Boot 3 与微服务 · 知识库讲义

> 文档定位：CampusLearn AI demo 知识库语料，对应课程 `courseId=1`《Java 后端实战：Spring Boot 3 与微服务》。
> 覆盖种子课程章节：Spring Boot 3 快速上手、依赖注入与自动配置、REST API 与统一响应、MyBatis-Plus 数据访问、事务与并发控制；并补充"微服务入门"。
> 技术基线：Java 21 LTS + Spring Boot 3.3.x + MyBatis-Plus 3.5.x（版本以项目 `TECH_STACK.md` 为准）。本文仅技术知识，不含价格、退款、更新、就业等产品承诺。

## 1. Spring Boot 3 快速上手
本节介绍 Spring Boot 3 的起步依赖、配置方式与启动流程，是后续章节的工程基础。

### 1.1 起步依赖（Starter）与工程结构

Spring Boot 的核心价值是"约定优于配置"：通过 starter 把某类能力所需的依赖聚合起来，再由自动配置按约定装配 Bean。典型 Web 工程只需引入 `spring-boot-starter-web`，即可获得 Spring MVC、内嵌 Tomcat 与 Jackson 依赖。推荐的包结构是启动类放在根包，业务按模块分包（如 `user`、`course`、`order`），使组件扫描范围覆盖全部子包；启动类用 `@SpringBootApplication` 标注，`main` 方法调用 `SpringApplication.run`。`@SpringBootApplication` 是组合注解，等价于 `@SpringBootConfiguration` + `@EnableAutoConfiguration` + `@ComponentScan`：分别标识配置类、开启自动配置、扫描当前包及子包下的组件。

### 1.2 配置方式与 Profile

Spring Boot 支持 `application.yml`/`properties`、环境变量、命令行参数等多层配置，优先级由外到内依次升高；多环境用 `application-{profile}.yml` 区分，通过 `spring.profiles.active` 或环境变量激活。配置建议用 `@ConfigurationProperties(prefix = "...")` 做类型化绑定（需配合 `@ConfigurationPropertiesScan` 或 `@EnableConfigurationProperties`），比散落的 `@Value` 更易校验与复用。敏感配置（数据库密码、API Key）必须来自环境变量，禁止写死在代码与配置文件中。

### 1.3 启动流程与常见启动失败

启动过程可概括为：创建 `SpringApplication` → 准备 `Environment`（加载配置、激活 profile）→ 创建 `ApplicationContext` → 执行 `BeanFactoryPostProcessor` 与 Bean 生命周期 → 刷新上下文并启动内嵌 Web 服务器。常见启动失败包括：端口被占用（`Web server failed to start`）、缺少数据源配置（`Failed to configure a DataSource`）、Bean 循环依赖或重复定义、Flyway 迁移校验和不匹配。排错时应先看异常栈最底部的 `Caused by`，再定位对应自动配置的条件评估结果（可用 `--debug` 输出条件报告）。

## 2. 依赖注入与自动配置
本节讲清 IoC 容器、依赖注入方式、自动配置条件与 AOP 代理机制。

### 2.1 IoC 容器与 Bean 生命周期

IoC（控制反转）把对象的创建与依赖装配交给容器。Bean 的典型生命周期是：读取 BeanDefinition → 实例化 → 属性注入 → 执行 `Aware` 回调 → `BeanPostProcessor` 前置处理 → 初始化方法（`@PostConstruct`、`InitializingBean`）→ 可用 → 容器关闭时执行销毁方法。Spring 默认单例作用域，因此 Bean 必须是无状态或线程安全的；有状态的请求数据应放在方法局部变量或请求作用域的 Bean 中。

### 2.2 构造器注入、字段注入与循环依赖

构造器注入能保证依赖不为空、便于单元测试，是首选方式；字段注入（`@Autowired` 直接标在字段上）隐藏依赖且难以在容器外构造，仅适合非核心代码。多个同类型 Bean 时用 `@Primary` 指定默认、用 `@Qualifier` 精确选择。循环依赖在构造器注入下会直接启动失败；字段/Setter 注入虽可通过三级缓存解决，但说明设计存在耦合，应通过抽取公共组件或事件解耦，而不是依赖容器"救场"。

### 2.3 自动配置原理与条件注解

自动配置类通过条件注解控制生效：`@ConditionalOnClass`（类路径存在某类才装配）、`@ConditionalOnMissingBean`（用户未定义时才装配默认实现）、`@ConditionalOnProperty`（开关配置）。Boot 3 通过 `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` 登记自动配置类（替代 Boot 2 的 `spring.factories`）。自定义 starter 时把自动配置类登记到该文件，并配合 `@AutoConfiguration` 使用。理解"用户定义优先、默认配置兜底"是排查"为什么我的配置没生效"的关键。

### 2.4 Spring AOP 与横切关注点

Spring AOP 基于动态代理实现：目标类实现接口时可用 JDK 动态代理，否则用 CGLIB 生成子类代理（Boot 默认 `spring.aop.proxy-target-class=true`，即优先 CGLIB）。切面由切点（Pointcut）与通知（Before/After/AfterReturning/AfterThrowing/Around）组成。`@Transactional`、`@Cacheable`、`@Async` 都依赖代理增强，因此同类内部方法自调用会绕过代理，导致注解"失效"；解决方式是把方法拆到另一个 Bean，或通过注入的代理对象调用。

## 3. REST API 与统一响应
本节介绍 REST 接口设计、参数校验、统一响应体与全局异常处理。

### 3.1 REST 设计、参数校验与 DTO

REST 风格强调"资源 + HTTP 方法"：`GET /courses` 查询列表、`POST /courses` 创建、`PUT/PATCH /courses/{id}` 更新、`DELETE /courses/{id}` 删除；状态码用 200/201/204/400/401/403/404/409/500 表达语义。请求参数用 DTO 接收并做 JSR-380 校验（`jakarta.validation` 的 `@NotNull`、`@Size`、`@Min` 等），Controller 类加 `@Validated` 或方法参数加 `@Valid`；校验失败交由全局异常处理统一转换为业务错误码。Controller 只负责路由与校验，业务逻辑放在 Service，禁止 Entity 直接出 Controller。

### 3.2 统一响应体与全局异常处理

统一响应通常包含 `code`（业务码）、`message`、`data`、`traceId` 四部分，HTTP 状态码与业务码解耦：例如参数错误返回 HTTP 200 + 业务码 4001，或 HTTP 400 + 业务码，团队内必须固定一套口径。全局异常用 `@RestControllerAdvice` + `@ExceptionHandler` 集中处理：业务异常映射为对应业务码与提示，未预期异常记录日志后返回 500/系统错误码，同时注意不要向客户端泄漏堆栈与 SQL 细节。

### 3.3 序列化、时间与字段脱敏

JSON 序列化默认由 Jackson 完成，常见坑包括：`LocalDateTime` 需要统一格式与时区；`Long` 型 ID 超出 JS 安全整数范围时前端会精度丢失（可用字符串返回或配置 `ToStringSerializer`）；循环引用导致栈溢出（用 DTO 切断实体关联或 `@JsonIgnore`）。手机号、邮箱、身份证等敏感字段在响应与日志中都要脱敏，日志禁止打印完整请求体中的敏感信息。

## 4. MyBatis-Plus 数据访问
本节介绍 MyBatis-Plus 的 CRUD、分页、复杂查询与数据访问层边界。

### 4.1 基础 CRUD、条件构造器与分页

MyBatis-Plus 在 MyBatis 之上提供 `BaseMapper<T>`（单表 CRUD）与 `IService<T>`/`ServiceImpl`（服务层封装）。条件查询用 `LambdaQueryWrapper` 避免手写字段名；分页需注册 `PaginationInnerInterceptor`，传入 `Page` 对象后自动改写 SQL 并返回总数。分页查询必须有上限（例如 pageSize 最大 100），禁止无 limit 的全表 `selectList` 直接返回前端。

### 4.2 复杂查询、批量操作与 N+1

单表 CRUD 优先用 MyBatis-Plus，复杂联表、聚合、动态条件落回 XML 映射（`<if>`、`<foreach>`、`<choose>`）。多 ID 查询用 `selectBatchIds` 或一次 `IN` 查询，禁止在循环中逐条调用 `selectById`（N+1 问题）；批量插入用 `saveBatch` 或自写批量 SQL。动态 SQL 中 `#{}` 是预编译参数、`${}` 是字符串拼接，用户可控输入必须用 `#{}`，排序字段等动态列名要做白名单校验，防止 SQL 注入。

### 4.3 数据访问层职责边界

Mapper 只做数据访问，不写业务判断；事务、缓存、远程调用都放在 Service 层。新增或修改的查询应通过 `EXPLAIN` 验证索引命中情况，并在交付记录中附执行计划；高频查询可考虑覆盖索引减少回表。实体类与 DTO/VO 必须分离，对象转换建议用 MapStruct 等映射工具，避免反射拷贝带来的字段遗漏。

## 5. 事务与并发控制
本节介绍事务注解生效规则、传播行为、隔离级别与并发控制手段。

### 5.1 `@Transactional` 生效规则与常见失效场景

`@Transactional` 基于 AOP 代理生效，因此：只能标在 public 方法上、必须通过代理调用（同类自调用失效）、异常默认只在 `RuntimeException`/`Error` 时回滚（受检异常需 `rollbackFor = Exception.class`）。常见失效场景包括：方法非 public、自调用、异常被 try-catch 吞掉、类未被 Spring 管理、多数据源未配置事务管理器、异步线程中执行事务操作。

### 5.2 传播行为与隔离级别

常用传播行为：`REQUIRED`（默认，加入当前事务，无则新建）、`REQUIRES_NEW`（挂起当前事务并新建独立事务）、`NESTED`（保存点，可局部回滚）、`SUPPORTS`/`NOT_SUPPORTED`/`MANDATORY`/`NEVER`（按场景选择）。MySQL InnoDB 默认隔离级别是 REPEATABLE READ，普通查询通过 MVCC 快照实现一致性读；锁定读（`SELECT ... FOR UPDATE`）在 RR 下会使用间隙锁防止幻读。隔离级别越高并发越低，应按业务一致性要求权衡，不要盲目调到 SERIALIZABLE。

### 5.3 并发控制手段与工程纪律

并发控制常用三类手段：唯一索引保证幂等（重复请求插入冲突即判定重复，成本最低）、乐观锁版本号（`version` 字段 + `UPDATE ... WHERE version = ?`，适合冲突少的更新）、悲观锁（`SELECT ... FOR UPDATE`，适合强竞争短事务）。事务范围要尽量短，禁止在事务内做 HTTP/RPC/模型调用等远程操作（长事务会持锁并放大故障面）；远程调用应放到事务提交后（可用 `TransactionSynchronization` 或事件机制）。Java 21 虚拟线程中，阻塞调用不要用 `synchronized` 包裹（会 pin 住载体线程），应使用 `ReentrantLock`。

### 5.4 事务排错清单

排错时按顺序检查：是否通过代理调用（自调用）、方法是否 public、异常类型是否触发回滚、是否被外层 try-catch 吞掉、数据库表引擎是否为 InnoDB、连接是否同一事务管理器、是否设置了只读事务却执行写操作。若出现死锁，数据库会选择一个事务回滚，应用应捕获并有限次重试；同时用 `SHOW ENGINE INNODB STATUS` 查看最近死锁信息，优化加锁顺序与索引访问路径。

## 6. 微服务入门：边界、调用与一致性
本节介绍微服务拆分边界、服务间调用的韧性设计与一致性方案。

### 6.1 先模块化单体，再按需拆分

拆分微服务的前提是业务边界清晰、团队与部署需要独立。服务应按业务能力（Bounded Context）与数据所有权划分，每个服务独占自己的数据库，禁止跨服务直接读对方的库。拆分前应先把单体内部模块边界做干净：模块之间只通过 Service 接口调用，不跨模块注入 Mapper 或 Entity；否则拆出去只会把耦合变成分布式耦合。过早拆分、按技术分层拆分（如所有 Controller 一个服务）都会带来额外复杂度。

### 6.2 同步调用与韧性设计

服务间同步调用（HTTP/REST）必须设置连接与读取超时、有限重试（仅幂等接口）与熔断降级；重试要配合退避与抖动，避免雪崩。调用链要有 traceId 串联日志与指标。对强一致要求高的写操作，应把"远程调用"移出本地事务：先落本地状态与 outbox 记录，再由异步任务投递并重试，保证最终一致。内部接口应做签名、鉴权与时间窗校验，不能默认内网可信。

### 6.3 分布式事务与演进路径

跨服务强一致代价很高，常见方案有 Saga（补偿事务）、TCC（Try-Confirm-Cancel）、可靠消息最终一致。多数教育/交易类业务可接受最终一致：本地事务 + 事件/outbox + 幂等消费。引入注册中心、网关、配置中心等基础设施要有明确收益，避免为了"微服务"而引入全套治理组件；单体 + 独立 AI 服务同样可以是合理架构。

## 7. 常见误区

| 误区 | 正确认识 |
| --- | --- |
| 用了 Spring Boot 就不用懂 Spring | 自动配置只是默认装配，排查问题仍需理解容器、代理与条件注解 |
| `@Transactional` 加在 private 或同类调用上也能生效 | 必须经代理调用，自调用与 private 方法不生效 |
| 事务里调用远程服务更"一致" | 长事务持锁且远程失败会拖垮主链路，应事务提交后再调用 |
| MyBatis-Plus 能替代 SQL 能力 | 复杂查询仍需手写 SQL、理解执行计划与索引 |
| 微服务一定比单体好 | 拆分增加网络、一致性、运维成本，边界不清时单体更优 |

## 8. 小结

- Spring Boot 3 基于 Java 17+ 与 `jakarta.*`，核心是 starter 依赖 + 自动配置 + 内嵌容器。
- 自动配置遵循"用户定义优先、条件注解兜底"；AOP 与事务都依赖代理，自调用会失效。
- REST 层要做好参数校验、统一响应与全局异常，Controller 不写业务逻辑、不返回 Entity。
- 数据访问优先 MyBatis-Plus，复杂查询落 XML，禁止 N+1 与无上限分页。
- 事务要短、远程调用要在事务外、并发控制优先唯一索引与乐观锁；虚拟线程下避免 `synchronized` 包裹阻塞调用。
- 微服务拆分应基于业务边界与数据所有权，同步调用需超时/熔断/幂等，跨服务一致性优先最终一致。
