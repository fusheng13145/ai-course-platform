-- 签到地理围栏：LOCATION 类型签到必须由教师设定中心点与半径，学生提交位置落在半径外拒绝签到。
-- 空值语义：历史 LOCATION 签到无中心点 → 学生端 fail-closed 提示教师重新发起，避免"任意位置可签"。
ALTER TABLE sign_ins
    ADD COLUMN location_latitude DOUBLE NULL COMMENT '定位签到中心点纬度（V59）' AFTER sign_code,
    ADD COLUMN location_longitude DOUBLE NULL COMMENT '定位签到中心点经度（V59）' AFTER location_latitude,
    ADD COLUMN location_radius_meters INT NULL COMMENT '定位签到允许半径（米，10–5000；V59）' AFTER location_longitude;
