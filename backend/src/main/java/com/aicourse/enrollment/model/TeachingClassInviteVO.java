package com.aicourse.enrollment.model;

import com.aicourse.enrollment.model.TeachingClass;
import lombok.Data;

import java.time.LocalDateTime;

/** 教学班邀请码出参。 */
@Data
public class TeachingClassInviteVO {

    private Long teachingClassId;
    private String teachingClassName;
    private String inviteCode;
    private LocalDateTime expiresAt;
    private Boolean enabled;

    public static TeachingClassInviteVO from(TeachingClass item) {
        TeachingClassInviteVO vo = new TeachingClassInviteVO();
        vo.setTeachingClassId(item.getId());
        vo.setTeachingClassName(item.getName());
        vo.setInviteCode(item.getInviteCode());
        vo.setExpiresAt(item.getInviteExpiresAt());
        vo.setEnabled(item.getInviteEnabled());
        return vo;
    }
}
