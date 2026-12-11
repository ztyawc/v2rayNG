# CN2 与 CN2 下载的 TCP 发送分片

节点编辑页为 `cn2` 和 `cn2_download` 分别提供 **TCP 发送分片** 开关，默认关闭。
开启后显示发送范围、分片长度、间隔和最大片数。切换为主线时关闭开关，保留参数；
切回 CN2 后需自行重新开启。保存、重新打开、分享和备份都保留节点自己的设置。

## 方案与适用范围

| 方案 | 结论 |
| --- | --- |
| 通用 TCP 发送分片 | 本次实现。复用 Xray FinalMask `fragment`，作用于客户端到节点的控制连接及 TCP 数据连接，无需服务端新增协议支持。 |
| TLS ClientHello 分片 | CN2 两种角色没有外层 TLS，`tlshello` 不适用，表单和分享导入拒绝该值。 |
| UDP/IP 分片或服务端下行分片 | 需要独立处理 MTU、重组或服务端发送行为。本开关不改变 UDP 帧和服务端的下行发送。 |

TCP 分片保留原字节流，Configure/CHAP、TCP 初始化、ACK 和连续 XOR 的编码均不变。
每个控制或数据 socket 单独计数，默认拆分最初三次 `Write`。参数中的发送范围是核心的
写调用计数，并不保证每次写出都对应独立的线上 TCP 包；操作系统和网络设备可能合并数据。
关闭开关不会生成 FinalMask 配置，也不会读取或更改全局 TLS/REALITY 分片开关。

该功能可调整上行握手和早期数据的发送形态，实际效果依赖网络与节点。
它不会增加带宽，不保证改善连接，较短分片或较长间隔可能增加耗时和触发超时。

## 参数与兼容性

| 项目 | 默认值 | 开启时允许值 |
| --- | --- | --- |
| 发送范围 | `1-3` | `1-1` 至 `1-8`，从第一次写调用开始 |
| 分片长度 | `50-100` 字节 | `1` 至 `4096`，单值或升序 `min-max` |
| 分片间隔 | `10-20` 毫秒 | `0` 至 `1000`，单值或升序 `min-max` |
| 每次发送最大片数 | `10` | `1` 至 `32`，单值 |

达到最大片数时将剩余字节合并为最后一片，因此最后一片可以超过配置的长度。
关闭状态允许保留尚未填完的参数，重新开启时必须先通过参数检查。

配置通过可选字段 `qyProxy.tcpFragment` 保存，旧备份没有此字段时继续关闭。
分享链接新增以下查询参数；未包含分片参数的旧链接保持原样：

```text
fragment=1&fragment-packets=1-3&fragment-length=50-100&fragment-interval=10-20&fragment-max-split=10
```

`fragment=0` 表示关闭。只要出现分片参数，就必须明确包含 `fragment=0` 或 `fragment=1`。
重复、未知参数以及开启时的非法范围会拒绝导入；主线不接受开启分片的链接。

## 原生实现与可复现检查

本次沿用 AndroidLibXrayLite gitlink `b75b58b88f36436d0cf0fe20bce35e56f0ba42e2`，
以及固定 Xray 源码 `5ca6f4b7d4dc20a881d4330e498892697627ec0c`。
[原生增量补丁](../patches/xray-core-qyproxy-fragment.patch)由
[构建脚本](../build-libv2ray.sh)在既有补丁之后应用，不修改 gitlink 或提交生成的 AAR。
最终 AAR 和 APK 仅构建 `arm64-v8a`。

统计和分片包装会遮住底层 TCP 半关闭接口。补丁仅在读/写半关闭时逐层寻找该接口，
优先调用包装自身提供的关闭方法，普通数据读写继续经过统计与分片层。
避免上传 EOF 无法传给节点、下载结束后等待超时的问题。

构建脚本执行 QyProxy 原生竞态和配置加载测试。独立运行相关检查：

```sh
cd AndroidLibXrayLite/.build/xray-core
GOWORK=off go test -race ./proxy/qyproxy/...
GOWORK=off go test ./infra/conf -run '^TestQyProxy'
```

分片用例通过真实 FinalMask 包装和独立解析的回环模拟节点，检查两种 CN2 角色的
控制与数据连接实际被拆分、较大 TCP 传输的字节完整性、半关闭、UDP 与 DNS 回复、
共享认证、关闭时等待工作线程退出以及阻塞握手的取消。
另外检查嵌套统计/分片包装、包装自身的关闭方法和不支持半关闭的代理链回退。

Android 检查从 `V2rayNG/` 执行：

```sh
./gradlew :app:testPlaystoreDebugUnitTest \
  --tests com.v2ray.ang.fmt.QyProxyFmtTest \
  --tests com.v2ray.ang.core.CoreOutboundBuilderQyProxyTest \
  --tests com.v2ray.ang.ui.server.QyProxyEditorViewModelTest
./gradlew :app:testPlaystoreDebugUnitTest :app:compilePlaystoreDebugKotlin \
  :app:assemblePlaystoreDebug :app:lintPlaystoreDebug
python3 ../scripts/check_native_packaging.py app/build/outputs/apk/playstore/debug --abis arm64-v8a
```

JUnit 覆盖默认关闭、节点间独立、分享/备份往返、旧格式、边界和非法参数、
按 GUID 恢复编辑、保存重开、主线切换，以及仅生成 TCP 分片配置。

## Not run

| 场景 | 阻碍 |
| --- | --- |
| ARM64 Android 上分别以 VPN、仅代理和 root 模式连接两种角色，检查 JNI、TCP/UDP/DNS、停止重连和网络切换 | `adb devices` 没有连接设备。回环 Go 测试不能代替 Android 服务及 JNI 的运行检查。 |
| 表单加载/错误/已加载/保存状态，触摸、键盘及 D-pad 操作；关闭分片或切换主线时焦点一次落到最终控件；IME 打开时遍历首尾控件并保存 | 没有适用的 ARM64 Android 设备。 |
| TalkBack 的语义树、单一行焦点、名称/开关状态/顺序与激活；Activity 重建后按 GUID 恢复；关闭重开后通过存储管理器检查参数 | 没有适用的 ARM64 Android 设备。ViewModel 模拟测试不验证实际无障碍、Activity 或 MMKV 设备行为。 |
| 真实 CN2/CN2 下载节点的登录、较长下载、吞吐、时延与网络兼容性对比 | 未提供有效节点凭据，手册示例不可直接登录。 |
