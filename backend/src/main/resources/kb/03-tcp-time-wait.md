# TCP `TIME_WAIT` 状态与四次挥手

- **所属领域**：`network`
- **适用主题**：TCP 四次挥手、主动关闭方 `TIME_WAIT`、2MSL 等待原理、短连接端口耗尽排查

## 一、核心问题：为什么主动关闭连接的一方不立刻释放，而要停在 `TIME_WAIT` 等 2MSL？

TCP 是面向连接、提供可靠字节流的协议，而底层 IP 网络可能出现**报文延迟、乱序、丢包与重复**。四次挥手中，**主动发起关闭（先发 `FIN`）**的一方在收到对方的 `FIN` 并发出最后一个 `ACK` 后，不能立刻彻底销毁连接状态，而是必须进入 `TIME_WAIT` 状态并持续 **2MSL**（Linux 中默认固定为 60 秒，即 `1MSL = 30s`）。

## 二、核心因果链

1. **谁会进入 `TIME_WAIT`**：只有**主动关闭连接**的一方（先发送第一个 `FIN` 的一端）才会进入 `TIME_WAIT`；被动关闭方收到最后一个 `ACK` 后直接进入 `CLOSED`。
2. **原因一：保证最后一个 `ACK` 可靠到达，让被动方正常关闭**：
   - 主动方发出的最后一个 `ACK` 可能在网络中丢失。
   - 被动关闭方处于 `LAST_ACK` 状态，如果迟迟收不到这个 `ACK`，会触发超时重传 `FIN`。
   - 主动方停留在 `TIME_WAIT` 期间，如果再次收到重传的 `FIN`，就能重发 `ACK` 并重置 2MSL 计时器；如果主动方早已销毁连接，内核收到重传 `FIN` 会直接回一个 `RST` 报错，导致被动方异常退出。
   - 1MSL 足够让最后一个 `ACK` 到达对端（或消亡），另 1MSL 足够让对端重传的 `FIN` 回到本端，因此需要 2MSL。
3. **原因二：防止旧连接的迷途报文污染复用同一四元组的新连接**：
   - TCP 连接由四元组（源 IP、源端口、目的 IP、目的端口）唯一标识。
   - 若主动方立刻关闭并迅速复用相同四元组建立新连接，网络中残留的、属于旧连接的延迟数据包可能在后续到达，并恰好落在新连接的接收窗口内，造成新连接数据错乱。
   - 等待 2MSL 后，本次连接在两个方向上产生的所有在途报文都已超过最大生存时间并在网络中自然消亡，新连接复用四元组才安全。
4. **高并发短连接为什么会触发端口耗尽**：
   - 当客户端或反向代理（如 Nginx 作为上游客户端）频繁主动关闭大量短连接时，大量临时端口（`ip_local_port_range`）会积压在 `TIME_WAIT` 状态 60 秒无法立即复用。
   - 一旦本机去往同一目标 IP:Port 的可用临时端口耗尽，新建连接就会报 `Cannot assign requested address`（`EADDRNOTAVAIL`）。

## 三、常见误区与辨析

- **误区 1：「`TIME_WAIT` 一定出现在服务端」**  
  错。谁**先调用 `close()` 主动发 `FIN`**，谁就进入 `TIME_WAIT`。HTTP/1.0 或反向代理短连接场景下，如果服务端或代理先关连接，它们就会堆积 `TIME_WAIT`。
- **误区 2：「大量 `TIME_WAIT` 应该直接开启 `tcp_tw_recycle` 解决」**  
  在 NAT 环境下，`tcp_tw_recycle` 会因不同客户端时钟时间戳不同而大量丢弃正常 `SYN` 包，Linux 4.12 起已彻底移除该参数。正确治理方式是优先启用 **HTTP Keep-Alive / 连接池** 减少短连接频繁建拆，其次结合业务场景评估开启 `net.ipv4.tcp_tw_reuse`（仅对作为客户端发起新连接生效且依赖 `tcp_timestamps`）或扩大本地端口范围。
- **误区 3：「`TIME_WAIT` 会占满系统内存导致宕机」**  
  单条 `TIME_WAIT` 在内核中只占用很小的结构（约几百字节），真正先触顶的通常是**同一目标四元组的可用本地端口数**。

## 四、典型工程场景与识别信号

- **典型场景**：压测或微服务短连接调用报 `Cannot assign requested address`、Nginx 反向代理上游未开长连接导致 `TIME_WAIT` 飙升、服务端重启端口绑定报 `Address already in use`（`SO_REUSEADDR`）。
- **同类题识别信号**：题干出现「四次挥手最后一个 `ACK` 丢失」「2MSL」「`TIME_WAIT` 堆积与端口耗尽」「`tcp_tw_reuse` 与 `SO_REUSEADDR`」「谁主动关闭谁进入 `TIME_WAIT`」。

## 五、公开一手出处

- IETF RFC 9293: Transmission Control Protocol (TCP) — Section 3.3.2 & Section 3.6 (TIME-WAIT State & 2MSL Quiet Time), https://datatracker.ietf.org/doc/html/rfc9293
- Linux Kernel Documentation: IP Sysctl (`tcp_tw_reuse`, `tcp_timestamps`, `ip_local_port_range`), https://docs.kernel.org/networking/ip-sysctl.html
