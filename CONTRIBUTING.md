# 参与开发

Atsume 以 GPL-3.0 发布。提交代码即表示你同意按 GPL-3.0 分发该贡献，并确认你有权提交相关内容。

## 开发环境

- Windows 10/11 x64
- JDK 17
- Maven 3.9+
- Flutter 3.50+
- Visual Studio 2022 C++ 生成工具

## 构建与测试

```powershell
mvn test
```

```powershell
cd client
flutter analyze
flutter test
```

生成 Windows 发布包：

```powershell
powershell -ExecutionPolicy Bypass -File scripts\package-windows.ps1
```

## 提交前检查

- 不提交 API Key、Cookie、账号凭据、浏览器 Profile、SQLite 数据库和日志；
- 不提交 `atsume-data/`、`dist/`、`build/`、`.cache/`；
- 新增脚本必须走现有脚本契约，并通过静态检查和沙箱测试；
- 不提交绕过验证码、付费墙或访问控制的代码；
- 新增功能需要错误处理、边界处理和测试；
- 修改公共逻辑时检查所有调用方。

## 数据源脚本

- 脚本只访问用户有权访问的站点；
- 不把 Cookie、Token 或账号信息写死在脚本里；
- 失败时给出可分类的错误，不要吞异常；
- 新增或修改脚本时说明目标站点、测试关键词和失败情况。

## PR 范围

大型功能请先开 Issue 讨论，避免实现方向与项目路线冲突。项目维护者可以拒绝与 Local-first 定位不符、维护成本过高或无法验证的贡献。
