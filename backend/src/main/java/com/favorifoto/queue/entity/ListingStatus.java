package com.favorifoto.queue.entity;

import com.favorifoto.queue.service.ApiException;
import org.springframework.http.HttpStatus;

public enum ListingStatus {
    DRAFT,
    SUBMITTED,
    APPROVED,
    REJECTED,
    SUSPENDED;

    public boolean canSubmit() {
        return this == DRAFT || this == REJECTED;
    }

    public boolean canToggleVisible() {
        return this == APPROVED;
    }

    /** Pure transition rule for Platform Admin moderation actions (APPROVE, REJECT, SUSPEND). */
    public ListingStatus transitionByPlatformAction(String action) {
        String normalized = action == null ? "" : action.trim().toUpperCase();
        return switch (normalized) {
            case "APPROVE" -> {
                if (this != SUBMITTED && this != SUSPENDED && this != REJECTED) {
                    throw new ApiException(HttpStatus.CONFLICT, "INVALID_LISTING_TRANSITION",
                            "Chỉ có thể phê duyệt Hồ sơ đang chờ duyệt, bị từ chối hoặc đang tạm ẩn");
                }
                yield APPROVED;
            }
            case "REJECT" -> {
                if (this != SUBMITTED) {
                    throw new ApiException(HttpStatus.CONFLICT, "INVALID_LISTING_TRANSITION",
                            "Chỉ có thể từ chối Hồ sơ đang ở trạng thái Chờ duyệt");
                }
                yield REJECTED;
            }
            case "SUSPEND" -> {
                if (this != APPROVED) {
                    throw new ApiException(HttpStatus.CONFLICT, "INVALID_LISTING_TRANSITION",
                            "Chỉ có thể tạm ẩn Hồ sơ đang được duyệt");
                }
                yield SUSPENDED;
            }
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REVIEW_ACTION",
                    "Hành động duyệt không hợp lệ (chỉ chấp nhận APPROVE, REJECT hoặc SUSPEND)");
        };
    }
}
