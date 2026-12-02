/**
 * 页面加载状态不再改写浏览器标签图标。
 *
 * 之前路由与请求加载时会把 favicon 换成紫色转圈动画，用户反馈标签页图标
 * 时有时无地变成圆圈，观感突兀。现在浏览器图标始终保留项目 Logo，加载
 * 状态交给页面自身的骨架/按钮反馈，不再制造额外视觉噪声。
 *
 * showLoading / hideLoading 保留同名接口，调用方无需改动；行为为空操作。
 */

function showLoading(): void {
  // 有意为空：保持 favicon 稳定，不做标签页动画。
}

function hideLoading(_force = false): void {
  // 有意为空：没有启动过图标动画，因此也无需还原。
  void _force
}

export { showLoading, hideLoading }
