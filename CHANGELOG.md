# Changelog

本插件所有版本的显著变更。格式基于 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)。

## [1.0.7]

### 修复

- DI 运行时映射：修复 Linux `/mnt` 路径误转 Windows 盘符、UNC 重复前缀、空 resolved 条目遮蔽 definitions，以及空 class/非字符串字段导致的死链与错误命中
- DI 文档与导航：FQN 不可解析时回退文件链接；文件路径统一 URL 编码与 HTML 转义；VFS 未见过文件时后台刷新并在 EDT 打开；文件文档优先选择同名非匿名类
- http.json / di-map.json 缓存：同路径 1s 复查改用单调时钟，路径变化立即绕开旧缓存；读取/解析失败保留最后有效模型，连续失败才告警，避免半写文件覆盖有效数据
- 设置页：非法 Json Path Dir 输入校验并回退默认目录；修复 PHP Binary Path / Json Path Dir 首尾空格导致 Apply 状态异常

### 优化

- DI 类型声明行标记按容器/行批量收集，并在每轮按 FQN 复用解析结果，避免重复索引查询与 PSI 遍历

## [1.0.6]

### 新增

- DI 接口绑定：优先读 apidocs 组件启动时生成的 `runtime/container/di-map.json`（运行时真实容器映射，覆盖闭包工厂等静态分析收不到的绑定）；class 为空的映射点击链接打开工厂定义文件；文件缺失或未收录时回退原静态分析

### 变更

- 设置项 "Http Json Path" 改为 "Json Path Dir"：由 http.json 文件路径改为 apidocs JSON 目录（http.json、di-map.json 同目录），默认 `runtime/container`（留空按默认处理）；旧设置值失效后回退默认目录

### 优化

- API 路由标记：生成请求按 http.json 的 OpenAPI 参数定义补齐骨架——`requestBody` 生成 JSON body（解析 `$ref` DTO、嵌套对象/数组，样例值按 example > default > enum > 类型占位），query/path 参数拼入 URL；仅 2026.2+ 生效，低版本保持裸请求行
- http.json / di-map.json 读取加 1s 复查间隔：间隔内直接用缓存（含文件不存在态），避免行标记逐元素回调反复 stat 磁盘
- DI 绑定跳转不再用 `refreshAndFindFileByPath` 兜底（同步 VFS 刷新跑在 EDT 上会卡 UI）；行标记锚点改为叶子元素，消除平台 Performance warning

## [1.0.5]

### 新增

- API 路由(apidocs):解析 `runtime/container/http.json`(可在设置页配置路径),Search Everywhere 新增 "Routes" 标签页,按路由/方法名搜索并跳转到 `x-code-path` 指向的控制器方法
- API 路由标记:路由方法名旁显示 API 图标,点击生成 `POST http://host/path` 请求并追加到 Scratches 下 `<控制器名>.http`(HTTP Client 格式);一个方法对应多个路由时弹出列表选择

### 优化

- 命令执行 Terminal 页签复用：菜单命令、命令行标记、XXL-JOB 标记执行时，已有 "Hyperf" 页签空闲则在其中执行（不再每次开新页签）；页签被关闭或 shell 忙（如 start 常驻进程）时开新页签

## [1.0.4]

### 新增

- XXL-JOB 标记运行：`#[XxlJob]` 注解的 Job 类（实现 JobHandlerInterface）/方法名旁运行按钮，点击弹窗输入 `--params` 后在 Terminal 执行 `execute:xxl-job --handler=<name>`（需安装 hyperf/xxl-job-incubator）

## [1.0.3]

### 新增

- 视图模板：`view()` / `RenderInterface::render()` / `getContents()` / `FactoryInterface::make()` 模板名补全与跳转（点语法 + `pkg::name` 命名空间，按 view.php 的 view_path / namespaces 解析）
- AOP 切面：`#[Aspect]` 注解与 `AbstractAspect` 的 `$classes` / `$annotations` 中 `'FQN::method'` 字符串跳转；支持 `Foo::class . '::method'` 拼接写法与方法名 `*` 通配；类名已知时方法名输入补全
- 缓存监听器：`#[Cacheable(listener: "...")]` / `#[FailCache]` 与 `new DeleteListenerEvent("...")` 监听器名的补全与定向互跳
- DI 接口绑定：悬停接口时文档弹窗末尾追加 `Dependencies: \FQN` 生效实现链接（可点击跳转）；覆盖项目 dependencies.php 与 vendor ConfigProvider 绑定，支持 `PriorityDefinition` 权重（生效规则与框架 ProviderConfig::merge / DefinitionSourceFactory 逐条对齐）
- Crontab：`#[Crontab(callback: "...")]` 回调方法名的补全与跳转
- Crontab：rule 表达式悬停显示最近 5 次执行时间
- Hyperf 顶级菜单：代码生成（devtool gen:*）与常用命令（describe:routes、migrate、start 等）在内置 Terminal 执行；PHP Binary Path 可配置（设置页 → 项目 CLI 解释器 → PATH 回退）
- 命令行标记：`Hyperf\Command\Command` 子类类名旁运行按钮，点击在 Terminal 执行（有参数先弹输入框）
- BASE_PATH 路径：`BASE_PATH . '/a/b'` 拼接链中字符串的子目录/文件补全与跳转
- 字符串字面量内输入字母时自动弹出补全（无建议不弹）

### 修复

- 项目在 WSL 文件系统时，菜单命令的 UNC 脚本路径转换
- 替换平台 internal API 调用（`ParameterList.getParameter(String, int)`），消除 Marketplace 验证告警

## [1.0.2]

### 修复

- 多份 vendor 副本（如 WSL 项目嵌套 vendor）时验证规则补全不生效

## [1.0.1]

### 新增

- 验证规则补全与悬停中文文档（FormRequest::rules()、ValidatorFactory::make()/validate() 规则数组、$scenes 值、DTO 注解 `#[Validation(...)]`）
- env() 补全在字符串字面量内未生效；支持文件名含点号的配置文件前缀
- env() 环境变量键的索引与补全跳转
- 支持 Hyperf 3.1+ 配置文件名包含点号（a.b.php → 前缀 a.b）

## [1.0.0]

### 新增

- 路由 Controller 补全与跳转（兼容 Hyperf 3.x @method 魔术 Router 写法）
- config() / ConfigInterface::get/has 配置键索引、补全与跳转
- trans() / __() 翻译键索引、补全与跳转
