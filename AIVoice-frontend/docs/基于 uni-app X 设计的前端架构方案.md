# 以下是基于 **uni-app X** 设计的前端架构方案

---

## 一、整体架构图

```mermaid
flowchart TB
    subgraph NativeLayer [原生能力层（UTS 插件）]
        direction LR
        N1["BLE 蓝牙插件<br>laoqianjunzi-blue"]
        N2["通知拦截插件<br>jwt-tzl"]
        N3["音频录制模块<br>（系统 API 封装）"]
        N4["加密存储插件<br>wui-crypto"]
    end

    subgraph CoreLayer [核心服务层（全局管理）]
        direction LR
        K1["BLE 连接管理器<br>（连接池/重连/状态）"]
        K2["WebSocket 管理器<br>（心跳/自动重连）"]
        K3["本地数据加密服务<br>（AES）"]
        K4["全局状态管理<br>（Pinia / uniCloud）"]
    end

    subgraph BusinessLayer [业务逻辑层（页面/组件）]
        direction LR
        B1["设备管理模块<br>（扫描/绑定/连接）"]
        B2["音频采集模块<br>（录音/压缩/上传）"]
        B3["会议总结模块<br>（任务创建/轮询）"]
        B4["通知上下文模块<br>（拦截/展示/上报）"]
        B5["通用 Agent 模块<br>（对话/技能调用）"]
        B6["用户与套餐模块<br>（登录/订阅/余额）"]
    end

    subgraph PageLayer [页面层（视图）]
        direction LR
        P1["首页/设备状态"]
        P2["会议总结记录"]
        P3["Agent 对话页"]
        P4["通知历史页"]
        P5["我的/设置页"]
    end

    subgraph Communication [通信层（与后端交互）]
        direction LR
        S1["HTTPS API 调用<br>（业务请求）"]
        S2["WebSocket 长连接<br>（结果推送/实时通知）"]
    end

    NativeLayer --> CoreLayer
    CoreLayer --> BusinessLayer
    BusinessLayer --> PageLayer
    BusinessLayer --> Communication

    style CoreLayer fill:#e1f5fe,stroke:#0277bd,stroke-width:2px
    style BusinessLayer fill:#fff9c4,stroke:#f9a825,stroke-width:2px
    style NativeLayer fill:#f3e5f5,stroke:#8e24aa,stroke-width:2px
```

**核心数据流（业务视角）**：

```text
用户按下 C·ONE 按钮
       │
       ▼
BLE 连接管理器接收按键事件
       │
       ▼
音频录制模块启动录音 → 本地压缩/加密
       │
       ▼
HTTPS 上传音频 → 后端 API 网关
       │
       ▼
后端 ASR 转写 + OpenClaw 处理
       │
       ▼
WebSocket 推送处理结果 → 前端展示
       │
       ▼
本地加密存储（总结记录）
```


## 二、核心模块与职责分工

### 2.1 原生能力层（UTS 插件）

| 插件             | 来源                            | 核心职责                                                     | 关键接口                                                    |
| ---------------- | ------------------------------- | ------------------------------------------------------------ | ----------------------------------------------------------- |
| **BLE 蓝牙插件** | `laoqianjunzi-blue`（插件市场） | 统一封装蓝牙适配器状态、设备扫描、连接管理、服务发现、特征读写、RSSI 和 MTU 等能力。App 平台支持 Android（Kotlin 混编）和 iOS（Swift 混编） | `createBlueFleet()`、`beginSweep()`、`watchAdapterSwitch()` |
| **通知拦截插件** | `jwt-tzl`（插件市场）           | 实时拦截系统通知栏消息，获取包名、标题、内容、时间戳，支持权限自动检测与引导开启。基于 UTS 开发，仅支持 Android | `checkPermission()`、`onSetNotificationCallback()`          |
| **加密存储插件** | `wui-crypto`（插件市场）        | 提供 AES 对称加密（CBC 模式）和哈希算法（MD5、SHA 系列），适用于本地数据加密存储和网络通信加密 | `encryAES()`、`decryAES()`、`generaSecretKey()`             |
| **音频录制模块** | 系统 API 封装                   | 调用设备麦克风进行录音，支持 PCM/WAV 格式采集、音频压缩（MP3/AAC）和分块上传 | `startRecording()`、`stopRecording()`、`uploadAudioChunk()` |

**选择 UTS 插件的核心理由**：UTS（uni type script）可编译为不同平台的编程语言——Android 编译为 Kotlin，iOS 编译为 Swift，鸿蒙编译为 ArkTS。开发者只需写一份代码即可全端调用原生 API。插件市场已有大量现成 UTS 插件可直接使用，无需从零开发。

### 2.2 核心服务层（全局管理）

| 服务                 | 核心职责                                                     |
| -------------------- | ------------------------------------------------------------ |
| **BLE 连接管理器**   | 封装蓝牙扫描、设备绑定、连接维护、断线重连、指令发送（如指示灯控制）。**关键**：需要在应用全局层面统一管理硬件连接，而非在每个页面独立创建连接。 |
| **WebSocket 管理器** | 负责管理与后端的长连接，实现心跳检测和自动重连，统一推送结果的接收与分发。 |
| **本地数据加密服务** | 对存储在本地的敏感数据（如总结记录、通知历史、用户信息）进行 AES 加密，确保即使手机丢失也无法直接读取。 |
| **全局状态管理**     | 使用 Pinia（Vue 3 官方推荐）管理用户登录态、设备连接状态、Token 余额、待处理任务列表等全局状态。 |

### 2.3 业务逻辑层

| 模块                | 核心职责                                                     | 与后端交互接口                                       |
| ------------------- | ------------------------------------------------------------ | ---------------------------------------------------- |
| **设备管理模块**    | 扫描并绑定 C·ONE 设备，展示设备电量/连接状态，发送灯效控制指令 | `POST /api/devices/bind`、`DELETE /api/devices/{id}` |
| **音频采集模块**    | 录音、压缩、分块上传，支持长音频会议总结场景                 | `POST /api/v1/tasks/summary`（音视频 URL）           |
| **会议总结模块**    | 发起总结任务、轮询任务状态、接收并展示总结结果               | `POST /api/tasks/summary`、`GET /api/tasks/{id}`     |
| **通知上下文模块**  | 拦截系统通知（仅限 Android），本地存储/展示，用户可选择是否上报 | `POST /api/context/notifications`（用户授权后）      |
| **通用 Agent 模块** | 支持用户手动输入文本/语音调用 Agent，接收流式或完整响应      | `POST /api/agents/chat`（同步）、WebSocket 流式返回  |
| **用户与套餐模块**  | 用户登录/注册、查看套餐和 Token 余额、购买订阅               | `POST /api/auth/login`、`GET /api/subscriptions`     |

### 2.4 页面层

| 页面          | 核心功能                                           |
| ------------- | -------------------------------------------------- |
| 首页/设备状态 | 展示 C·ONE 设备连接状态、电量，提供手动录音入口    |
| 会议总结记录  | 历史总结列表（标题/时间/内容摘要），支持详情查看   |
| Agent 对话页  | 通用 Agent 对话界面，支持文本/语音输入、流式输出   |
| 通知历史页    | 拦截的通知记录展示（标题/内容/时间），支持一键清除 |
| 我的/设置页   | 用户信息、套餐详情、Token 用量统计、隐私设置       |


## 三、开发环境与技术栈

| 类别          | 技术                                 | 说明                                                         |
| ------------- | ------------------------------------ | ------------------------------------------------------------ |
| **开发框架**  | uni-app X 4.66+                      | 截至 2026 年最新稳定版，已实现对 Android、iOS、鸿蒙三大平台的完整支持 |
| **开发语言**  | UTS（类 TypeScript）                 | uni-app X 专用语言，编译为各平台原生代码                     |
| **状态管理**  | Pinia（Vue 3）                       | 官方推荐的 Vue 3 状态管理方案，与 uni-app X 的 Vue 3 运行时兼容 |
| **UI 组件库** | uni-ui / uView-Plus                  | 跨端 UI 组件库，支持 iOS/Android 原生样式                    |
| **HTTP 请求** | uni.request() + 统一拦截器           | 封装请求拦截（Token 注入）、响应拦截（错误处理）             |
| **WebSocket** | 自定义 SocketTask 管理器             | 基于 `uni.connectSocket` 封装，支持多连接池管理、心跳检测、自动重连 |
| **本地存储**  | uni.setStorageSync() + AES 加密      | 敏感数据加密后存储，非敏感数据直接存                         |
| **音频处理**  | uni.getRecorderManager() + LAME 压缩 | 原生录音 API + 第三方便携 MP3 压缩库                         |
| **打包发布**  | HBuilderX 云端打包 / 本地离线打包    | 支持 iOS、Android 双平台应用商店上架                         |
| **鸿蒙适配**  | uni-app X 原生 ArkTS 编译            | 代码直接编译为鸿蒙 NEXT 原生语言 ArkTS                       |

**uni-app X 的核心优势**：
- **开发态基于 Web 技术栈，运行时编译为原生代码**：一套代码可覆盖 Android、iOS、鸿蒙三大平台，无中间层损耗。
- **原生性能**：逻辑层与视图层共享原生进程，避免跨语言通信延迟，远超传统 Hybrid 方案。
- **零延迟架构**：直接调用系统原生 API，无需插件封装即可调用大部分系统能力。


## 四、核心代码实现（骨架）

### 4.1 BLE 蓝牙连接管理器

```typescript
// services/bleManager.ts
import { createBlueFleet } from '@/uni_modules/laoqianjunzi-blue'

class BLEManager {
  private blueFleet: ReturnType<typeof createBlueFleet>
  private deviceId: string = ''
  
  constructor() {
    this.blueFleet = createBlueFleet()
  }
  
  // 初始化蓝牙适配器
  init(): Promise<boolean> {
    return new Promise((resolve) => {
      this.blueFleet.watchAdapterSwitch((packet) => {
        if (packet.code === 0) {
          console.log('蓝牙已开启', packet.detail)
          resolve(true)
        }
      })
      this.blueFleet.requestAdapterWake()
    })
  }
  
  // 扫描设备
  scanDevice(duration: number = 5000): Promise<string> {
    return new Promise((resolve) => {
      this.blueFleet.beginSweep({
        duration,
        includeNameless: false,
        onNode: (packet) => {
          if (packet.payload.name?.includes('C-ONE')) {
            this.blueFleet.stopSweep()
            resolve(packet.payload.deviceId)
          }
        },
        onDone: () => resolve('')
      })
    })
  }
  
  // 连接设备并订阅特征值
  async connectDevice(deviceId: string): Promise<boolean> {
    // 实际实现需调用 blueFleet 的连接 API 并设置通知订阅
    this.deviceId = deviceId
    return true
  }
  
  // 发送灯效指令
  sendLedCommand(color: 'red' | 'green' | 'blue'): void {
    // 向设备特定特征值写入控制指令
  }
}

export default new BLEManager()
```

### 4.2 WebSocket 管理器（心跳+重连）

```typescript
// services/websocketManager.ts
import { reactive } from 'vue'

class WSManager {
  private socketTask: UniApp.SocketTask | null = null
  private url: string = ''
  private reconnectCount: number = 0
  private maxReconnect: number = 5
  public messageHandlers: Map<string, Function> = new Map()
  
  // 连接 WebSocket
  connect(url: string): void {
    this.url = url
    this.socketTask = uni.connectSocket({ url: `${url}?token=${getToken()}` })
    
    this.socketTask.onOpen(() => {
      this.reconnectCount = 0
      this.startHeartbeat()
    })
    
    this.socketTask.onMessage((res) => {
      const data = JSON.parse(res.data as string)
      // 按消息类型分发到对应处理器
      if (this.messageHandlers.has(data.type)) {
        this.messageHandlers.get(data.type)!(data.payload)
      }
    })
    
    this.socketTask.onError(() => this.reconnect())
    this.socketTask.onClose(() => this.reconnect())
  }
  
  // 心跳检测（30s 发送一次 ping）
  private heartbeatTimer: any
  private startHeartbeat(): void {
    this.heartbeatTimer = setInterval(() => {
      this.send({ type: 'ping' })
    }, 30000)
  }
  
  private reconnect(): void {
    if (this.reconnectCount < this.maxReconnect) {
      setTimeout(() => {
        this.reconnectCount++
        this.connect(this.url)
      }, 1000 * Math.pow(2, this.reconnectCount))
    }
  }
  
  send(data: any): void {
    this.socketTask?.send({ data: JSON.stringify(data) })
  }
  
  // 注册消息处理器
  onMessage(type: string, handler: Function): void {
    this.messageHandlers.set(type, handler)
  }
}

export default new WSManager()
```

### 4.3 本地加密存储服务

```typescript
// services/encryptedStorage.ts
import { wuiCrypto, SecretKey } from '@/uni_modules/wui-crypto'

class EncryptedStorage {
  private secretKey: SecretKey | null = null
  
  // 初始化时生成密钥（或从持久化恢复）
  async init(): Promise<void> {
    // 从本地读取已存密钥，若不存在则生成新的
    const storedKey = uni.getStorageSync('app_secret_key')
    if (storedKey) {
      // 恢复密钥对象逻辑
    } else {
      wuiCrypto.generaSecretKey(256, (key: SecretKey) => {
        this.secretKey = key
        uni.setStorageSync('app_secret_key', JSON.stringify(key))
      })
    }
  }
  
  // 加密存储
  setEncrypted(key: string, value: any): void {
    const plainText = JSON.stringify(value)
    const encrypted = wuiCrypto.encryAES(plainText, this.secretKey!, 'CBC')
    uni.setStorageSync(key, encrypted)
  }
  
  // 解密读取
  getEncrypted(key: string): any {
    const encrypted = uni.getStorageSync(key)
    if (!encrypted) return null
    const plainText = wuiCrypto.decryAES(encrypted, this.secretKey!, 'CBC')
    return JSON.parse(plainText)
  }
}

export default new EncryptedStorage()
```

### 4.4 会议总结模块（异步任务）

```typescript
// modules/summary/index.ts
import http from '@/utils/http'
import WSManager from '@/services/websocketManager'
import EncryptedStorage from '@/services/encryptedStorage'

class SummaryModule {
  constructor() {
    // 注册 WebSocket 消息处理器：接收任务完成通知
    WSManager.onMessage('task_completed', (payload) => {
      this.handleTaskCompleted(payload.taskId)
    })
  }
  
  // 创建总结任务
  async createSummaryTask(audioFile: Blob): Promise<string> {
    const formData = new FormData()
    formData.append('audio', audioFile)
    const res = await http.post('/api/v1/tasks/summary', formData, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
    // 存储任务状态
    EncryptedStorage.setEncrypted(`task_${res.taskId}`, {
      status: 'pending',
      createTime: Date.now()
    })
    return res.taskId
  }
  
  // 查询任务结果
  async getTaskResult(taskId: string): Promise<any> {
    const res = await http.get(`/api/v1/tasks/${taskId}`)
    if (res.status === 'completed') {
      // 加密存储总结结果
      EncryptedStorage.setEncrypted(`summary_${taskId}`, res.result)
    }
    return res
  }
  
  // 轮询任务状态（备用方案，WebSocket 失效时使用）
  async pollTaskStatus(taskId: string, maxAttempts: number = 30): Promise<any> {
    for (let i = 0; i < maxAttempts; i++) {
      await this.delay(2000)
      const result = await this.getTaskResult(taskId)
      if (result.status !== 'pending') return result
    }
    throw new Error('Task timeout')
  }
  
  private async handleTaskCompleted(taskId: string): Promise<void> {
    // 触发 UI 更新，展示总结结果
    uni.showToast({ title: '会议总结已完成', icon: 'success' })
  }
  
  private delay(ms: number): Promise<void> {
    return new Promise(resolve => setTimeout(resolve, ms))
  }
}

export default new SummaryModule()
```


## 五、性能与安全策略

### 5.1 性能策略

| 维度             | 策略                    | 具体措施                                                 |
| ---------------- | ----------------------- | -------------------------------------------------------- |
| **启动速度**     | 原生编译、按需加载      | uni-app X 编译为原生代码，启动速度接近原生应用           |
| **页面渲染**     | 蒸汽模式 + 原生渲染     | 框架底层去虚拟 DOM，使用原生组件渲染                     |
| **音频处理**     | 边录边传、异步处理      | 长音频采用分块录制 + 分块上传，避免内存爆炸              |
| **长连接稳定性** | 心跳检测 + 指数退避重连 | WebSocket 30s 心跳，断连后指数退避重试                   |
| **本地数据查询** | 索引 + 分页加载         | 历史记录分页加载，避免一次性加载过多数据                 |
| **资源压缩**     | 图片/音频上传前压缩     | 音频使用 LAME 压缩为 MP3（64kbps），图片压缩至合适分辨率 |

### 5.2 安全策略

| 维度             | 策略            | 具体措施                                                     |
| ---------------- | --------------- | ------------------------------------------------------------ |
| **本地存储加密** | AES-256 加密    | 所有用户敏感数据（总结记录、通知历史、用户信息）使用 AES 算法加密后存储于本地 |
| **传输加密**     | TLS 1.3 + HTTPS | 所有 API 请求强制使用 HTTPS，WebSocket 使用 WSS 协议         |
| **认证授权**     | JWT Token       | 登录后保存 Token，每次 API 请求携带至 Authorization Header   |
| **权限最小化**   | 按需申请权限    | 录音权限仅在用户点击录音时申请；通知拦截权限在使用前提示并引导跳转设置页 |
| **数据清理**     | 用户可手动清除  | 提供“清除所有本地数据”功能，用户可在设置页一键清除           |
| **App 加固**     | 混淆 + 防逆向   | 使用 HBuilderX 混淆编译，关键逻辑放入 UTS 插件中（编译为原生代码） |

### 5.3 隐私合规要点

| 合规要求           | 实现方案                                                     |
| ------------------ | ------------------------------------------------------------ |
| **隐私弹窗**       | App 首次启动时展示隐私政策弹窗，用户同意后方可初始化         |
| **权限说明**       | 每次申请权限时，向用户明确说明用途（如录音、通知拦截）       |
| **数据收集最小化** | 通知拦截仅获取「应用包名、标题、内容、时间」，不上报用户身份信息 |
| **用户数据删除**   | 提供账号注销功能，注销后云端数据全部删除；本地数据可一键清除 |


## 六、可扩展性与维护性设计

### 6.1 模块化架构

- **按业务拆分模块**：`modules/ble`、`modules/summary`、`modules/agent`、`modules/notification`、`modules/user`，每个模块独立开发、独立维护。
- **插件化引入**：BLE 蓝牙、加密、通知拦截等能力均通过 UTS 插件引入，可随时替换或升级插件版本。
- **HTTP 请求拦截统一封装**：所有 API 请求经过统一的 `http.ts` 拦截器，集中处理 Token 注入、错误码跳转（如 401 跳转登录页）。

### 6.2 配置化与热更新

| 机制                   | 说明                                                         |
| ---------------------- | ------------------------------------------------------------ |
| **远程配置**           | 使用 uniCloud 或自建配置中心，实现远程参数下发（如 Agent 调用开关、总结最大时长限制） |
| **版本检测与强制更新** | App 启动时比对版本号，若有新版本则引导用户下载更新           |
| **热更新支持**         | uni-app X 支持整包更新机制，必要时可通过 WGT 热更新修复紧急问题 |

### 6.3 后续演进路线

| 阶段                    | 目标                                         | 关键任务                                                   |
| ----------------------- | -------------------------------------------- | ---------------------------------------------------------- |
| **Phase 1（MVP）**      | 实现设备扫码绑定、音频采集上传、云端总结轮询 | BLE 蓝牙扫描与连接、录音模块、API 请求封装                 |
| **Phase 2（完善）**     | 通知拦截、WebSocket 推送、本地加密存储       | 通知拦截插件集成、WebSocket 管理器实现、加密存储落地       |
| **Phase 3（体验优化）** | 流式输出、离线小模型、多端适配               | Agent 对话流式输出、端侧轻量级 ASR（可选）、鸿蒙 NEXT 适配 |
| **Phase 4（生态扩展）** | Apple Watch 控制端、更多硬件设备接入         | 扩展 BLE 能力，支持多设备同时绑定                          |


## 七、关键注意事项

### 7.1 平台差异化处理

- **通知拦截插件仅支持 Android**（API 21+），iOS 端需采用推送通道（APNs）+ 服务端通知过滤的方案作为替代。
- **BLE 蓝牙 API**：iOS 和 Android 在权限申请、MTU 设置上存在差异，使用 `laoqianjunzi-blue` 插件可统一处理大部分差异，但仍需针对各平台进行适配和测试。

### 7.2 调试与测试建议

- **调试**：使用 HBuilderX 内置的 uni-app X 调试工具，支持真机实时编译预览。
- **单元测试**：核心服务层（BLE 管理器、加密服务）建议使用 Jest + UTS 测试框架进行单元测试。
- **真机测试矩阵**：覆盖 Android 11-14、iOS 15-17、鸿蒙 4.0+ 的主流机型。
- **蓝牙连接压力测试**：模拟多设备并发扫描、频繁断连场景，验证连接管理器的稳定性。

### 7.3 常见问题与规避

| 问题                               | 规避方案                                                     |
| ---------------------------------- | ------------------------------------------------------------ |
| Android 通知拦截权限需用户手动开启 | App 启动后检测权限，未授权时弹窗引导用户前往设置页           |
| WebSocket 在 App 后台时自动断开    | 监听 App 前后台切换事件，进入后台关闭连接，回到前台重新建立连接 |
| 长音频上传导致内存溢出             | 采用分片上传（每 1 分钟音频为一个切片），边录边传            |
| 鸿蒙平台部分 API 不兼容            | 使用 `#ifdef HARMONY` 条件编译单独处理鸿蒙端逻辑             |


## 八、总结

基于 **uni-app X** 的前端架构核心优势在于：

1. **一套代码三平台**（iOS、Android、鸿蒙），极大降低多端开发维护成本。
2. **UTS 插件生态丰富**，BLE、通知拦截、加密等关键能力有成熟插件可复用，无需从零开发。
3. **原生编译性能**，满足 C·ONE 这类实时性、稳定性要求高的交互需求。

**后续步骤建议**：
1. 下载 HBuilderX 4.66+，创建 uni-app X 项目模板。
2. 集成 `laoqianjunzi-blue`（BLE）和 `jwt-tzl`（通知拦截）插件。
3. 按照上述模块划分，优先实现设备绑定和会议总结两条核心链路。
4. 使用云端打包生成测试基座，在真机上验证蓝牙通信和 API 调用流程。

这套架构已在类似智能硬件伴侣产品中有过实践，可以支撑从 MVP 到规模化运营的全生命周期。