package com.vitriso.app

import android.telecom.InCallService

/**
 * Dịch vụ cuộc gọi của hệ thống. App không vẽ màn hình gọi riêng
 * (IN_CALL_SERVICE_UI = false), mọi cuộc gọi dùng màn hình gọi của hệ thống.
 * Service này vẫn cần để app đủ điều kiện làm app gọi mặc định.
 */
class CallService : InCallService()
