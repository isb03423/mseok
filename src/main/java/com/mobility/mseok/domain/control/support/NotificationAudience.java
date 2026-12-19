package com.mobility.mseok.domain.control.support;

public enum NotificationAudience {
    ALL,
    FACILITY,
    CONTROL,
    HIDDEN;

    public boolean includes(Long notificationFacilityId, Long viewerFacilityId) {
        if (viewerFacilityId == null) {
            return this == ALL || this == CONTROL;
        }
        return (this == ALL || this == FACILITY) && viewerFacilityId.equals(notificationFacilityId);
    }
}
