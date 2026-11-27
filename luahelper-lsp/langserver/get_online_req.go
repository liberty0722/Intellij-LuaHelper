package langserver

import (
	"context"

	"luahelper-lsp/langserver/log"
)

// GetOnlineParams 全局颜色配置
type GetOnlineParams struct {
	Req int `json:"Req"` // 参数无意义
}

// GetOnlineReturn 在线的返回
type GetOnlineReturn struct {
	Num int `json:"Num"` // 所有在线的人数
}

// 插件在线人数
var onlinePeopleNum int = 0

// GetOnlineReq 获取当前所有在线人数的接口
func (l *LspServer) GetOnlineReq(ctx context.Context, vs GetOnlineParams) (onlineReturn GetOnlineReturn, err error) {
	log.Debug("GetOnlineReq num=%d", onlinePeopleNum)
	onlineReturn.Num = onlinePeopleNum
	return
}

// UDPReportOnline 上报协程 (disabled for open-source release)
func (l *LspServer) UDPReportOnline() {
	// Telemetry reporting has been removed for the open-source version.
	// Previously this function reported usage data to an external server.
	log.Debug("UDPReportOnline disabled")
}
