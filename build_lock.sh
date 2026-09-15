#!/bin/bash
# LensCabin 项目编译锁机制
# 用于避免多个AI助手同时编译打包同一个项目，导致冲突

LOCK_FILE="/tmp/lenscabin_build.lock"
LOCK_TIMEOUT=300  # 锁超时时间（秒），5分钟

# 获取锁
acquire_lock() {
    local owner="$1"
    local start_time=$(date +%s)

    while true; do
        if [ ! -f "$LOCK_FILE" ]; then
            # 锁文件不存在，创建锁文件
            echo "$owner" > "$LOCK_FILE"
            echo "$(date +%s)" >> "$LOCK_FILE"
            echo "✅ 获取锁成功，所有者：$owner"
            return 0
        else
            # 锁文件存在，检查是否超时
            local lock_owner=$(head -1 "$LOCK_FILE")
            local lock_time=$(tail -1 "$LOCK_FILE")
            local current_time=$(date +%s)
            local elapsed=$((current_time - lock_time))

            if [ $elapsed -gt $LOCK_TIMEOUT ]; then
                # 锁超时，强制获取锁
                echo "⚠️  锁超时（${elapsed}秒），强制获取锁，原所有者：$lock_owner"
                echo "$owner" > "$LOCK_FILE"
                echo "$(date +%s)" >> "$LOCK_FILE"
                return 0
            else
                # 锁未超时，等待
                echo "⏳ 等待锁释放，当前所有者：$lock_owner，已等待：${elapsed}秒..."
                sleep 5

                # 检查是否等待超时
                local wait_elapsed=$((current_time - start_time))
                if [ $wait_elapsed -gt $LOCK_TIMEOUT ]; then
                    echo "❌ 等待锁超时，放弃获取锁"
                    return 1
                fi
            fi
        fi
    done
}

# 释放锁
release_lock() {
    local owner="$1"

    if [ -f "$LOCK_FILE" ]; then
        local lock_owner=$(head -1 "$LOCK_FILE")
        if [ "$lock_owner" = "$owner" ]; then
            rm -f "$LOCK_FILE"
            echo "✅ 释放锁成功，所有者：$owner"
            return 0
        else
            echo "⚠️  锁所有者不匹配，当前所有者：$lock_owner，请求释放者：$owner"
            return 1
        fi
    else
        echo "⚠️  锁文件不存在，无需释放"
        return 0
    fi
}

# 检查锁状态
check_lock() {
    if [ -f "$LOCK_FILE" ]; then
        local lock_owner=$(head -1 "$LOCK_FILE")
        local lock_time=$(tail -1 "$LOCK_FILE")
        local current_time=$(date +%s)
        local elapsed=$((current_time - lock_time))

        echo "🔒 锁状态：已锁定"
        echo "   所有者：$lock_owner"
        echo "   锁定时间：$(date -d @$lock_time '+%Y-%m-%d %H:%M:%S')"
        echo "   已持续：${elapsed}秒"
        return 0
    else
        echo "🔓 锁状态：未锁定"
        return 0
    fi
}

# 主函数
case "$1" in
    acquire)
        acquire_lock "$2"
        ;;
    release)
        release_lock "$2"
        ;;
    check)
        check_lock
        ;;
    *)
        echo "用法：$0 {acquire|release|check} [所有者名称]"
        echo "  acquire <所有者>  - 获取锁"
        echo "  release <所有者>  - 释放锁"
        echo "  check             - 检查锁状态"
        exit 1
        ;;
esac
