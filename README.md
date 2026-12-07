# zh-tools

面向业务项目的 Java / Kotlin 工具库，提供 Map 过滤条件 DSL、JPA / MyBatis-Plus 查询适配、HTTP 请求及 Excel / Word / PDF 处理能力。

这是依赖库聚合项目，不是可直接启动的应用。推荐按需引入模块，而不是一次引入所有依赖。

> 当前预发布：`v0.0.8-rc1`。已完成第一轮兼容性重构，尚未完成使用方集成验证，不建议直接替换生产依赖。

## 环境

- 构建：JDK 17、Maven 3.9、Python 3（兼容性检查脚本）。
- 编译目标：Java 8 字节码；尚未在 Java 8 运行时完整验证。
- 基础栈：Spring Boot 2.5.6、Kotlin 1.9.10、`javax.servlet`。
- 不能因为存在 Boot 3 自动配置入口，就认为整个库已兼容 Boot 3 / Jakarta。

## 模块

所有 Maven 坐标的 groupId 均为 `io.github.p-nickzhang-q`，各模块独立版本。

| 目录 | artifactId | 本次预发布版本 | 主要能力 |
| --- | --- | --- | --- |
| 根项目 | `zh-tools` | `0.0.8-rc1` | 父 POM、依赖版本登记 |
| `common` | `zh-tools-common` | `0.1.2-rc1` | FilterMap、过滤解析器、列表查询、时间、JSON、OkHttp |
| `jpa` | `zh-tools-jpa` | `0.0.8-rc1` | Specification 适配、基础 Repository / Service / Controller |
| `mybatis-plus` | `zh-tools-mybatisplus` | `0.1.3-rc1` | QueryWrapper 适配、通用 Service、SQL 查询辅助 |
| `map-to-sql` | `map-to-sql` | `0.0.9-rc1` | Kotlin 查询 DSL、JSON 转 SQL、多数据库方言 |
| `excel` | `zh-tools-excel` | `0.0.8-rc1` | 导入校验、多 Sheet 导出、模板填充 |
| `word` | `zh-tools-word` | `0.0.8-rc1` | Word 段落、表格模板填充 |
| `pdf` | `zh-tools-pdf` | `0.0.8-rc1` | PDF 文本读取、字段提取、下载响应 |
| `services` | `zh-tools-services` | `1.0.2-rc1` | Redis 延时任务及自动配置 |
| `all` | `zh-tools-all` | `0.0.8-rc1` | 聚合 common、excel、pdf、map-to-sql，并非所有模块 |

`jpa-test` 和 `mybatis-plus-test` 是独立的业务式集成测试应用，不作为发布依赖。

## 获取与依赖

### 试用本次预发布

本次通过 `mvn deploy` 生成的产物发布在仓库内 `maven-repo/`，推送 GitHub 后可直接通过 raw 地址引用。在业务项目 POM 中添加：

```xml
<repositories>
    <repository>
        <id>zh-tools-github</id>
        <url>https://raw.githubusercontent.com/p-nickzhang-q/java-tools/master/maven-repo/</url>
    </repository>
</repositories>

<dependencies>
    <dependency>
        <groupId>io.github.p-nickzhang-q</groupId>
        <artifactId>zh-tools-common</artifactId>
        <version>0.1.2-rc1</version>
    </dependency>
</dependencies>
```

需要 JPA 时引入 `zh-tools-jpa:0.0.8-rc1`，需要 MyBatis-Plus 时引入 `zh-tools-mybatisplus:0.1.3-rc1`。它们会传递依赖对应版本的 common。

新版本和历史版本共用该 Maven 仓库。本次 RC 不覆盖历史坐标，也不把第三方 Maven 缓存提交进该目录。

[GitHub Releases](https://github.com/p-nickzhang-q/java-tools/releases) 提供版本说明和源码归档；Release 页面地址不能直接作为 Maven 仓库地址。这不是 Maven Central 发布。

## 过滤条件示例

### 构造 FilterMap

```java
import zh.tools.common.map.FilterMap;

FilterMap<String, Object> filter = FilterMap.newFilterMap()
        .set("name", "%Alice%")
        .wrapper("age", age -> age.set("$ge", 18).set("$lt", 60))
        .set("deletedAt", "$n");
```

常用语义：

| 输入 | 含义 |
| --- | --- |
| `set("age", 18)` | 等于 |
| `wrapper("age", m -> m.set("$gt", 18))` | 大于；另有 `$ge`、`$lt`、`$le`、`$ne`、`$eq` |
| `wrapper("age", m -> m.set("$between", Arrays.asList(18, 60)))` | 范围 |
| `set("id", Arrays.asList(1, 2))` | IN |
| `set("name", "%Alice%")` | 模糊匹配 |
| `set("deletedAt", "$n")` / `"$nn"` | 为空 / 不为空 |
| `wrapList("$or", ...)` / `wrapList("$and", ...)` | 条件分组 |

逻辑分组：

```java
FilterMap<String, Object> filter = FilterMap.newFilterMap()
        .wrapList("$or", alternatives -> {
            alternatives.add(FilterMap.newFilterMap().set("name", "Alice"));
            alternatives.add(FilterMap.newFilterMap().set("age", 25));
        });
```

### JPA

业务 Repository 继承 `BaseRepositorySupport<User, Long>`，Service 继承 `BaseFilterService<User, Long>` 并实现 `repository()`，即可调用：

```java
List<User> users = userService.filter(filter);
Page<User> page = userService.filter(filter, PageRequest.of(0, 20));
```

JPA 支持关联属性路径，例如 `department.name`；具体可用条件取决于实体映射和属性类型。

### MyBatis-Plus

只需要生成 QueryWrapper 时：

```java
QueryWrapper<User> wrapper = new FilterParser<User>().parseFilter(filter);
List<User> users = userMapper.selectList(wrapper);
```

`CommonService` 提供分页查询和排序，`FilterRequest.page` 从 0 开始；适配器内部转换为 MyBatis-Plus 的页码。

### Kotlin

```kotlin
val filter = FilterMap.newFilterMap()
    .wrapper("age") { it.set("\$ge", 18) }
    .set("name", "Alice")
```

## 构建与测试

```bash
# 编译全部模块，不连接测试数据库
mvn -B -DskipTests clean compile

# 编译全部 Java/Kotlin 测试，但不执行
mvn -B -DskipTests test-compile

# 执行不依赖内网 MySQL 的库测试
mvn -B -pl common,jpa,mybatis-plus,pdf,word,excel -am clean test

# 检查验证脚本自身
python3 -m unittest discover -s scripts -p 'test_*.py' -v

# 与可信基线比较，离线模式要求本地依赖已缓存
python3 scripts/verify.py --baseline 431b0e6 --offline
```

Maven 不在 PATH 时可通过 `MAVEN=/path/to/mvn` 指定。自动验证在临时目录构建，不清理原模块 target，不执行 install/deploy，报告写入 `target/verification/`。

当前验证包含 122 个 Java/Kotlin 库测试及 11 个 Python 验证脚本测试；9 个发布模块的 157 个类与重构基线的公开及受保护 JVM 签名一致。签名相同不等于行为或所有下游项目完全兼容。

**不要把根目录 `mvn test` 或 `-Pci` 当成离线测试命令。** 根模块包含两个连接外部 MySQL 的集成应用；Maven 的 profile 模块列表不会排除根列表中的模块。

## 升级注意事项

- 本次保留模块和公开入口，不移除既有传递依赖；升级前仍应在使用方编译、启动和测试环境验证。
- services 的历史 **1.0.0 双参数** `TaskModule.registerSubtype(name, clazz)` 与当前源码的**单参数**方法不同。本次 RC 没有修复该历史差异；使用 1.0.0 的业务项目不要直接升级 services。
- Redis 调度本轮没有重构，不提供可靠重试或恰好执行一次的保证。车辆锁车等有副作用任务必须单独验证。
- JPA 与 MyBatis-Plus 的通配符、日期边界语义存在差异；本次保留原行为。
- H2 测试不能代替 MySQL 方言验证；生成 SQL 的字段名和原始 SQL 输入仍需由业务方约束。
- Word 成功导出返回的 `XWPFDocument` 由调用方关闭；失败时库关闭未返回文档。不同文档入口的流所有权见重构计划。
- 动态 `ExcelExport` 默认列宽处理器在 EasyExcel 3.1.0 下存在异常，使用时应覆盖 `registerWriteHandler()`；部分列表模板填充入口仍会捕获并打印异常。

## 开发与发布

新 Kotlin 生产文件沿用 `src/main/java` 混编约定；测试支持 `src/test/java` 和 `src/test/kotlin`。所有模块版本需同时维护根 POM 的 dependencyManagement 和相应模块版本。

`distributionManagement` 指向当前多模块根目录下的 `maven-repo/`。发布前先验证，再在根目录运行：

```bash
# 跳过已单独验证的测试执行；仍会编译测试源码
export JAVA_HOME=/path/to/jdk-17
mvn -B -DskipTests \
  "-DaltReleaseDeploymentRepository=local-repo-release::default::file:$PWD/maven-repo/" \
  "-DaltDeploymentRepository=local-repo-release::default::file:$PWD/maven-repo/" \
  deploy
```

显式覆盖 release 和通用部署目标，避免本机 settings.xml 将发布重定向到其他仓库。该命令生成各发布模块的 JAR、源码包、POM 和校验文件，Java 模块附带 Javadoc（纯 Kotlin 模块不生成 Javadoc），并更新 Maven 元数据；两个集成测试模块配置为不 deploy。检查 Git diff 后，只提交本项目 groupId 下的新产物和元数据，再推送 GitHub。不要提交本机缓存的第三方依赖，也不要覆盖已有版本。

项目未配置许可证文件；使用、再分发或商业集成前，请与维护者确认授权。

## 进一步阅读

- [测试范围与独立 MySQL 测试](docs/testing.md)
- [自动兼容性检查与限制](docs/verification.md)
- [重构计划、验证记录与剩余事项](docs/refactoring-plan.md)
