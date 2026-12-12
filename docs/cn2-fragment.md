# CN2 与 CN2 下载的 TCP 发送分片

节点编辑页为 `cn2` 和 `cn2_download` 分别提供 **TCP 发送分片** 开关，默认关闭。
开启后显示发送范围、分片长度、间隔和最大片数。切换为主线时关闭开关，保留参数；
切回 CN2 后需自行重新开启。保存、重新打开、分享和备份都保留节点自己的设置。

## 方案与适用范围

| 方案 | 结论 |
| --- | --- |
| 通用 TCP 发送分片 | 复用 Xray `fragment`。CN2 拆分控制和 TCP 数据连接的早期写入；CN2 下载仅在数据通道握手成功后拆分应用数据。无需服务端新增协议支持。 |
| TLS ClientHello 分片 | CN2 两种角色没有外层 TLS，`tlshello` 不适用，表单和分享导入拒绝该值。 |
| UDP/IP 分片或服务端下行分片 | 需要独立处理 MTU、重组或服务端发送行为。本开关不改变 UDP 帧和服务端的下行发送。 |

TCP 分片保留原字节流，Configure/CHAP、TCP 初始化、ACK 和连续 XOR 的编码均不变。
CN2 每个控制或数据 socket 单独计数；CN2 下载在收到数据通道的 14 字节 ACK 后，
才为该连接创建分片器，从应用数据的第一次写入开始计数，默认拆分前三次 `Write`。
下载角色的 Configure、CHAP、心跳和数据通道初始化报文不经过分片器。参数中的发送范围是核心的
写调用计数，并不保证每次写出都对应独立的线上 TCP 包；操作系统和网络设备可能合并数据。
关闭开关不会生成分片配置，也不会读取或更改全局 TLS/REALITY 分片开关。

## CN2 下载兼容性修正

用户报告下载角色使用默认参数开启分片后无法联网。提供的日志确认核心成功启动，
测速的 `IOException` 未包含底层失败阶段；同时有大量 IPv6 目标被送入仅支持 IPv4 的传输。
新增的完整 Xray 出站回环测试在旧方式下仍能通过，因此不能据此声称已复现真实节点故障。

本次将下载角色的分片移到登录、数据通道初始化和 ACK 之后，避免拆分这些协商报文。
通过原生出站的 `settings.tcpFragment` 传入参数，控制连接不再使用通用 FinalMask 包装。
普通 CN2 仍采用之前的方式。每节点持久化字段、分享参数和默认值保持兼容。

当主代理标签 `proxy` 对应 CN2 下载节点时，其代理 DNS 服务器使用 `UseIPv4` 查询策略，
避免继续向应用提供该传输无法承载的 AAAA 结果。直接路由的 DNS 服务器按已有入站标签识别，
保留原查询策略；该调整不写回用户的 IPv6 或 DNS 偏好，也不增加直连回退。
已经缓存的 IPv6 地址和应用硬编码的 IPv6 目标仍不能由此 IPv4 协议承载。

控制登录、目标解析、TCP 和 UDP 建连错误现在会在默认 warning 日志等级显示对应阶段，
便于复测时区分认证、DNS、建连和测速失败。日志不输出凭据或完整节点链接。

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
下载角色的后续修正由 [下载分片增量补丁](../patches/xray-core-qyproxy-download-fragment.patch)应用。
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
普通 CN2 控制与数据连接实际被拆分、下载角色的控制/初始化写入完整且应用数据实际拆为小片、
较大 TCP 传输的字节完整性、半关闭、UDP 与 DNS 回复、
共享认证、关闭时等待工作线程退出以及阻塞握手的取消。
另外检查嵌套统计/分片包装、包装自身的关闭方法和不支持半关闭的代理链回退。
下载默认参数还经过实际 Xray 出站管理器、TCP 传输层和 UDP DNS 的回环传输测试，
配置加载检查涵盖原生分片字段、非法范围、旧原生 JSON 格式和每服务器 IPv4 DNS 策略。

Android 检查从 `V2rayNG/` 执行：

```sh
./gradlew :app:testPlaystoreDebugUnitTest \
  --tests com.v2ray.ang.fmt.QyProxyFmtTest \
  --tests com.v2ray.ang.core.CoreOutboundBuilderQyProxyTest \
  --tests com.v2ray.ang.core.CoreConfigManagerQyProxyDownloadDnsTest \
  --tests com.v2ray.ang.ui.server.QyProxyEditorViewModelTest
./gradlew :app:testPlaystoreDebugUnitTest :app:compilePlaystoreDebugKotlin \
  :app:assemblePlaystoreDebug :app:lintPlaystoreDebug
python3 ../scripts/check_native_packaging.py app/build/outputs/apk/playstore/debug --abis arm64-v8a
```

JUnit 覆盖默认关闭、节点间独立、分享/备份往返、旧格式、边界和非法参数、
按 GUID 恢复编辑、保存重开、主线切换，以及下载原生分片参数和只限制代理 DNS 的运行时配置。

## Not run

| 场景 | 阻碍 |
| --- | --- |
| ARM64 Android 上分别以 VPN、仅代理和 root 模式连接两种角色，检查 JNI、TCP/UDP/DNS、停止重连和网络切换 | `adb devices` 没有连接设备。回环 Go 测试不能代替 Android 服务及 JNI 的运行检查。 |
| 表单加载/错误/已加载/保存状态，触摸、键盘及 D-pad 操作；关闭分片或切换主线时焦点一次落到最终控件；IME 打开时遍历首尾控件并保存 | 没有适用的 ARM64 Android 设备。 |
| TalkBack 的语义树、单一行焦点、名称/开关状态/顺序与激活；Activity 重建后按 GUID 恢复；关闭重开后通过存储管理器检查参数 | 没有适用的 ARM64 Android 设备。ViewModel 模拟测试不验证实际无障碍、Activity 或 MMKV 设备行为。 |
| 真实 CN2/CN2 下载节点的登录、较长下载、吞吐、时延与网络兼容性对比 | 未提供有效节点凭据，手册示例不可直接登录。 |
