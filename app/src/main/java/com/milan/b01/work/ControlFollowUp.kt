package com.milan.b01.work

import com.milan.b01.domain.ControlCompletionResult

/**
 * 控车终态之后要不要补一份车况。
 *
 * 规则唯一，抽成纯函数是为了钉住 0.4.9 之前的回归：当时只有
 * [ControlCompletionResult.Unconfirmed] 才拉车况，**成功**只翻控制字段的乐观值，
 * 于是小组件点完锁车只变了“已上锁”，续航、SOC、车门状态和“车况 HH:mm”
 * 仍是上一条指令之前的快照——用户看到的就是“控制完不刷新”。
 *
 * 判断依据只有“这一次有没有把请求发到车端”：
 * - [ControlCompletionResult.Confirmed]、[ControlCompletionResult.Sent]、
 *   [ControlCompletionResult.Unconfirmed] 都发出去过，车端状态已经变了，必须补拉；
 * - [ControlCompletionResult.Queued] 还在排队，[ControlCompletionResult.Failed]
 *   根本没到车端，[ControlCompletionResult.Ignored] 是“已经有人处理过这行”，
 *   都没有可刷新的新车况。
 */
internal fun ControlCompletionResult.deliveredToCar(): Boolean = when (this) {
    ControlCompletionResult.Confirmed,
    is ControlCompletionResult.Sent,
    is ControlCompletionResult.Unconfirmed,
    -> true

    is ControlCompletionResult.Queued,
    is ControlCompletionResult.Failed,
    is ControlCompletionResult.Ignored,
    -> false
}
