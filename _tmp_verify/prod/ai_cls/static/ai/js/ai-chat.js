/**
 * AI Agent 对话前端逻辑
 */

let chatHistory = [];
let isSending = false;

// 页面加载完成后初始化
document.addEventListener('DOMContentLoaded', function() {
    initChatInput();
    loadTokenBalance();
});

// 初始化输入框
function initChatInput() {
    const input = document.getElementById('chatInput');
    const sendBtn = document.getElementById('sendBtn');

    // 自动调整高度
    input.addEventListener('input', function() {
        this.style.height = 'auto';
        this.style.height = Math.min(this.scrollHeight, 150) + 'px';
    });

    // Enter 发送，Shift+Enter 换行
    input.addEventListener('keydown', function(e) {
        if (e.key === 'Enter' && !e.shiftKey) {
            e.preventDefault();
            sendMessage();
        }
    });
}

// 加载 Token 余额
function loadTokenBalance() {
    // TODO: 调用接口获取 Token 余额
    document.getElementById('tokenBalance').textContent = '加载中...';
    setTimeout(() => {
        document.getElementById('tokenBalance').textContent = '10,000';
    }, 500);
}

// 发送消息
async function sendMessage() {
    if (isSending) return;

    const input = document.getElementById('chatInput');
    const userInput = input.value.trim();
    if (!userInput) return;

    // 清空输入框
    input.value = '';
    input.style.height = 'auto';

    // 移除空状态
    const emptyState = document.querySelector('.empty-state');
    if (emptyState) emptyState.remove();

    // 显示用户消息
    appendMessage('user', userInput);

    // 显示加载动画
    const loadingId = showLoading();

    isSending = true;
    document.getElementById('sendBtn').disabled = true;

    try {
        // 调用后端接口
        const response = await fetch('/merchant/api/ai/chat', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({
                agentType: AGENT_TYPE,
                userInput: userInput,
                sessionId: getSessionId(),
                history: chatHistory,
                maxTokens: 2000,
                context: {
                    storeId: STORE_ID,
                    userId: USER_ID,
                    username: USERNAME,
                    userRole: USER_ROLE
                }
            })
        });

        const result = await response.json();

        // 移除加载动画
        removeLoading(loadingId);

        if (result.success) {
            // 显示 AI 回复
            appendMessage('assistant', result.message);

            // 如果有草稿，显示草稿卡片
            if (result.draftData && Object.keys(result.draftData).length > 0) {
                appendDraftCard(result.draftType, result.draftData, result.draftId);
            }

            // 如果有建议，显示建议按钮
            if (result.suggestions && result.suggestions.length > 0) {
                appendSuggestions(result.suggestions);
            }

            // 记录对话历史
            chatHistory.push({ role: 'user', content: userInput });
            chatHistory.push({ role: 'assistant', content: result.message });

            // 限制历史记录长度
            if (chatHistory.length > 20) {
                chatHistory = chatHistory.slice(-20);
            }
        } else {
            // 显示错误
            let errorMsg = result.message || '请求失败，请稍后重试';
            if (result.blocked) {
                errorMsg = '⚠️ ' + (result.blockReason || '请求被拦截');
            }
            appendMessage('assistant', errorMsg);
        }
    } catch (error) {
        removeLoading(loadingId);
        appendMessage('assistant', '❌ 网络异常：' + error.message);
    } finally {
        isSending = false;
        document.getElementById('sendBtn').disabled = false;
        input.focus();
    }
}

// 追加消息
function appendMessage(role, content) {
    const messagesDiv = document.getElementById('chatMessages');
    const msgDiv = document.createElement('div');
    msgDiv.className = 'message ' + role;

    const avatar = document.createElement('div');
    avatar.className = 'avatar';
    avatar.innerHTML = role === 'assistant' ? '🤖' : '👤';

    const bubble = document.createElement('div');
    bubble.className = 'bubble';
    bubble.textContent = content;

    msgDiv.appendChild(avatar);
    msgDiv.appendChild(bubble);
    messagesDiv.appendChild(msgDiv);

    // 滚动到底部
    scrollToBottom();
}

// 显示加载动画
function showLoading() {
    const messagesDiv = document.getElementById('chatMessages');
    const msgDiv = document.createElement('div');
    msgDiv.className = 'message assistant';
    msgDiv.id = 'loading-' + Date.now();

    const avatar = document.createElement('div');
    avatar.className = 'avatar';
    avatar.innerHTML = '🤖';

    const bubble = document.createElement('div');
    bubble.className = 'bubble';
    bubble.innerHTML = '<div class="typing-indicator"><span></span><span></span><span></span></div>';

    msgDiv.appendChild(avatar);
    msgDiv.appendChild(bubble);
    messagesDiv.appendChild(msgDiv);
    scrollToBottom();

    return msgDiv.id;
}

// 移除加载动画
function removeLoading(id) {
    const loading = document.getElementById(id);
    if (loading) loading.remove();
}

// 追加草稿卡片
function appendDraftCard(draftType, draftData, draftId) {
    const messagesDiv = document.getElementById('chatMessages');
    const lastMsg = messagesDiv.lastElementChild;

    const card = document.createElement('div');
    card.className = 'draft-card';

    let fieldsHtml = '';
    for (const [key, value] of Object.entries(draftData)) {
        if (value !== null && value !== '' && typeof value !== 'object') {
            const label = formatFieldName(key);
            fieldsHtml += `<div class="draft-field"><span class="label">${label}</span><span class="value">${value}</span></div>`;
        }
    }

    card.innerHTML = `
        <div class="draft-header">
            <span class="draft-title"><i class="fas fa-file-alt me-2"></i>${formatDraftType(draftType)}</span>
            <span class="draft-badge">待审核</span>
        </div>
        ${fieldsHtml}
        <div class="draft-actions">
            <button class="btn btn-primary" onclick="viewDraft('${draftType}', ${draftId})">
                <i class="fas fa-eye me-1"></i>查看详情
            </button>
            <button class="btn btn-outline" onclick="submitDraft('${draftType}', ${draftId})">
                <i class="fas fa-check me-1"></i>提交审核
            </button>
        </div>
    `;

    if (lastMsg && lastMsg.classList.contains('message')) {
        lastMsg.querySelector('.bubble').appendChild(card);
    } else {
        messagesDiv.appendChild(card);
    }

    scrollToBottom();
}

// 追加建议按钮
function appendSuggestions(suggestions) {
    const messagesDiv = document.getElementById('chatMessages');
    const lastMsg = messagesDiv.lastElementChild;

    const sugDiv = document.createElement('div');
    sugDiv.className = 'suggestions';

    suggestions.forEach(s => {
        const btn = document.createElement('button');
        btn.className = 'suggestion-btn';
        btn.textContent = s;
        btn.onclick = function() {
            document.getElementById('chatInput').value = s;
            sendMessage();
        };
        sugDiv.appendChild(btn);
    });

    if (lastMsg && lastMsg.classList.contains('message')) {
        lastMsg.querySelector('.bubble').appendChild(sugDiv);
    } else {
        messagesDiv.appendChild(sugDiv);
    }

    scrollToBottom();
}

// 查看草稿详情
function viewDraft(draftType, draftId) {
    if (draftId) {
        window.location.href = `/merchant/ai/drafts/${draftType}/${draftId}`;
    } else {
        alert('草稿ID为空，暂无法查看详情');
    }
}

// 提交草稿审核
function submitDraft(draftType, draftId) {
    if (draftId) {
        alert('草稿已提交审核，请在「草稿待办」中查看审核进度');
    } else {
        alert('草稿ID为空，暂无法提交');
    }
}

// 格式化字段名
function formatFieldName(key) {
    const map = {
        customerName: '客户姓名',
        customerPhone: '客户手机',
        prescription: '验光处方',
        recommendedLens: '推荐镜片',
        recommendedLensReason: '镜片推荐理由',
        recommendedFrame: '推荐镜架',
        recommendedFrameReason: '镜架推荐理由',
        framePrice: '镜架价格',
        lensPrice: '镜片价格',
        processingFee: '加工费',
        totalAmount: '合计金额',
        activityName: '活动名称',
        activityType: '活动类型',
        amount: '金额',
        reason: '原因',
        solution: '方案'
    };
    return map[key] || key;
}

// 格式化草稿类型
function formatDraftType(type) {
    const map = {
        SALES_ORDER: '预开单草稿',
        REFUND_COMPENSATE: '退款赔付草稿',
        MARKETING_ACTIVITY: '营销活动草稿',
        MARKETING_PROMOTE: '推广物料草稿',
        WAREHOUSE_INOUT: '仓库出入库草稿',
        BATCH_GOODS: '商品批量上架草稿',
        OPERATION_REPORT: '数据报表草稿',
        BUG_TASK: 'Bug工单'
    };
    return map[type] || type + ' 草稿';
}

// 获取会话ID
function getSessionId() {
    let sessionId = sessionStorage.getItem('ai_chat_session_' + AGENT_TYPE);
    if (!sessionId) {
        sessionId = 'sess_' + Date.now() + '_' + Math.random().toString(36).substr(2, 9);
        sessionStorage.setItem('ai_chat_session_' + AGENT_TYPE, sessionId);
    }
    return sessionId;
}

// 滚动到底部
function scrollToBottom() {
    const messagesDiv = document.getElementById('chatMessages');
    messagesDiv.scrollTop = messagesDiv.scrollHeight;
}
