package com.moemoesecretary.data

/** Lỗi chung của bộ thu thập (khớp errors.py). */
open class ScraperError(message: String? = null, cause: Throwable? = null) : Exception(message, cause)

/** Không tìm thấy trang nhân vật trên Wiki. */
class ShipNotFound(message: String? = null) : ScraperError(message)

/** Không kết nối được (mất mạng, timeout, máy chủ lỗi). */
open class NetworkError(message: String? = null, cause: Throwable? = null) : ScraperError(message, cause)

/** Có trang nhân vật nhưng không tìm thấy hình ảnh. */
class NoImageError(message: String? = null) : ScraperError(message)

/** Wiki từ chối yêu cầu (HTTP 403 / thử thách Anubis). KHÔNG thử lại và KHÔNG tìm cách vượt qua. */
class AccessBlocked(message: String? = null) : NetworkError(message)
