# -*- coding: utf-8 -*-
import io

# ============ WXML ============
w = io.open(r"D:\workspace-java\lenscabin-platform\lenscabin-miniapp\pages\tryon\tryon.wxml", encoding="utf-8").read()

old_analyzing = """          <!-- 分析中遮罩 -->
          <view wx:if="{{analyzing}}" class="analyzing-overlay">
            <view class="spinner"></view>
            <text class="analyzing-text">正在分析脸型...</text>
          </view>
          
          <!-- 试戴中遮罩 -->
          <view wx:if="{{submitting}}" class="analyzing-overlay">
            <view class="spinner"></view>
            <text class="analyzing-text">正在试戴...</text>
          </view>"""

new_analyzing = """          <!-- 分析中遮罩 -->
          <view wx:if="{{analyzing}}" class="analyzing-overlay">
            <image wx:if="{{photoUrl}}" src="{{photoUrl}}" mode="aspectFill" class="analyzing-bg"></image>
            <view class="analyzing-bg-mask"></view>
            <view class="ai-ring-wrap"><view class="ai-ring"></view><view class="ai-ring2"></view></view>
            <text class="ai-title">AI 正在分析</text>
            <text class="ai-sub">正在分析您的脸型，为你推荐合适的眼镜...</text>
            <view class="ai-dots"><view class="ai-dot"></view><view class="ai-dot mid"></view><view class="ai-dot"></view></view>
          </view>
          
          <!-- 试戴中遮罩 -->
          <view wx:if="{{submitting}}" class="analyzing-overlay">
            <image wx:if="{{photoUrl}}" src="{{photoUrl}}" mode="aspectFill" class="analyzing-bg"></image>
            <view class="analyzing-bg-mask"></view>
            <view class="ai-ring-wrap"><view class="ai-ring"></view><view class="ai-ring2"></view></view>
            <text class="ai-title">AI 正在试戴</text>
            <text class="ai-sub">正在将眼镜佩戴到您的照片上，约需 5~20 秒...</text>
            <view class="ai-dots"><view class="ai-dot"></view><view class="ai-dot mid"></view><view class="ai-dot"></view></view>
            <text class="ai-tip">AI 正在生成试戴效果，约需 20~60 秒，请勿关闭或切走页面...</text>
          </view>"""

assert old_analyzing in w, "WXML analyzing block NOT found"
w = w.replace(old_analyzing, new_analyzing)
io.open(r"D:\workspace-java\lenscabin-platform\lenscabin-miniapp\pages\tryon\tryon.wxml", "w", encoding="utf-8", newline="\n").write(w)
print("WXML OK")

# ============ WXSS ============
x = io.open(r"D:\workspace-java\lenscabin-platform\lenscabin-miniapp\pages\tryon\tryon.wxss", encoding="utf-8").read()

old_css = """.analyzing-overlay {
  position: absolute;
  inset: 0;
  background: rgba(0,0,0,0.6);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 20rpx;
}
.spinner {
  width: 64rpx;
  height: 64rpx;
  border: 6rpx solid rgba(255,255,255,0.3);
  border-top-color: #fff;
  border-radius: 50%;
  animation: spin 0.8s linear infinite;
}
@keyframes spin {
  to { transform: rotate(360deg); }
}
.analyzing-text {
  color: #fff;
  font-size: 28rpx;
}"""

new_css = """.analyzing-overlay {
  position: absolute;
  inset: 0;
  background: #f4f4f6;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 20rpx;
  overflow: hidden;
  z-index: 30;
}
.analyzing-bg {
  position: absolute;
  inset: -60rpx;
  width: 140%;
  height: 140%;
  filter: blur(28px) saturate(1.1) brightness(1.05);
  animation: lbBreath 7s ease-in-out infinite alternate;
}
.analyzing-bg-mask {
  position: absolute;
  inset: 0;
  background: linear-gradient(180deg, rgba(250,250,252,0.25), rgba(244,244,246,0.82) 55%, #eef0f3);
}
@keyframes lbBreath {
  from { transform: scale(1); }
  to { transform: scale(1.09); }
}
.spinner {
  width: 64rpx;
  height: 64rpx;
  border: 6rpx solid rgba(120,120,140,0.16);
  border-top-color: #d4af37;
  border-radius: 50%;
  animation: spin 0.8s linear infinite;
  box-shadow: 0 0 22rpx rgba(212,175,55,0.35);
}
@keyframes spin {
  to { transform: rotate(360deg); }
}
.analyzing-text {
  color: #6b6b76;
  font-size: 28rpx;
}
.ai-ring-wrap {
  position: relative;
  width: 110rpx;
  height: 110rpx;
  animation: ringPulse 1.6s ease-in-out infinite;
}
.ai-ring {
  position: absolute;
  inset: 0;
  border: 8rpx solid rgba(120,120,140,0.16);
  border-top-color: #d4af37;
  border-radius: 50%;
  animation: spin 0.8s linear infinite;
  box-shadow: 0 0 22rpx rgba(212,175,55,0.35);
}
.ai-ring2 {
  position: absolute;
  inset: 22rpx;
  border: 5rpx solid transparent;
  border-bottom-color: #c8a95a;
  border-radius: 50%;
  animation: spin 1.2s linear infinite reverse;
}
@keyframes ringPulse {
  0%,100% { transform: scale(1); }
  50% { transform: scale(1.12); }
}
.ai-title {
  font-size: 38rpx;
  font-weight: 600;
  color: #1c1c22;
  letter-spacing: 2rpx;
  background: linear-gradient(90deg,#1c1c22 20%,#b8860b 50%,#1c1c22 80%);
  background-size: 200% 100%;
  -webkit-background-clip: text;
  background-clip: text;
  -webkit-text-fill-color: transparent;
  animation: titleShimmer 2.4s linear infinite;
}
@keyframes titleShimmer {
  to { background-position: -200% 0; }
}
.ai-sub {
  font-size: 24rpx;
  color: #6b6b76;
  text-align: center;
  line-height: 1.6;
  max-width: 480rpx;
  animation: subFade 1.2s ease-in-out infinite alternate;
}
@keyframes subFade {
  from { opacity: 0.75; }
  to { opacity: 1; }
}
.ai-dots {
  display: flex;
  gap: 12rpx;
}
.ai-dot {
  width: 14rpx;
  height: 14rpx;
  border-radius: 50%;
  background: #c9c9d1;
  animation: bounce 1.3s ease-in-out infinite;
}
.ai-dot.mid {
  background: #e6c87c;
  animation-delay: 0.18s;
}
.ai-dot:nth-child(3) {
  animation-delay: 0.36s;
}
@keyframes bounce {
  0%,80%,100% { transform: scale(0.6); opacity: 0.4; }
  40% { transform: scale(1); opacity: 1; }
}
.ai-tip {
  position: absolute;
  bottom: 40rpx;
  left: 0;
  right: 0;
  text-align: center;
  font-size: 22rpx;
  color: #8a8a94;
  letter-spacing: 1rpx;
  padding: 0 40rpx;
  animation: subFade 1.6s ease-in-out infinite alternate;
}"""

assert old_css in x, "WXSS analyzing block NOT found"
x = x.replace(old_css, new_css)
io.open(r"D:\workspace-java\lenscabin-platform\lenscabin-miniapp\pages\tryon\tryon.wxss", "w", encoding="utf-8", newline="\n").write(x)
print("WXSS OK")
