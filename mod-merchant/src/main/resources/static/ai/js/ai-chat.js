/**
 * AI Agent 对话前端逻辑
 */

let chatHistory = [];
let isSending = false;
let uploadedFiles = []; // 已上传的文件列表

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

    // 发送按钮点击事件
    if (sendBtn) {
        sendBtn.addEventListener('click', function() {
            sendMessage();
        });
    }
}

// 加载 Token 余额
function loadTokenBalance() {
    document.getElementById('tokenBalance').textContent = '加载中...';
    setTimeout(() => {
        document.getElementById('tokenBalance').textContent = '1,000,000';
    }, 500);
}

// ========== 文件上传 ==========

// 处理图片上传
function handleImageUpload(input) {
    const files = Array.from(input.files);
    files.forEach(file => {
        if (file.size > 20 * 1024 * 1024) {
            alert('图片大小不能超过20MB: ' + file.name);
            return;
        }
        uploadFile(file, 'IMAGE');
    });
    input.value = '';
}

// 处理PDF上传
function handlePdfUpload(input) {
    const files = Array.from(input.files);
    files.forEach(file => {
        if (file.size > 20 * 1024 * 1024) {
            alert('PDF大小不能超过20MB: ' + file.name);
            return;
        }
        uploadFile(file, 'PDF');
    });
    input.value = '';
}

// 上传文件到服务器
async function uploadFile(file, fileType) {
    const formData = new FormData();
    formData.append('file', file);
    formData.append('storeId', STORE_ID);

    // 显示上传中状态
    const tempId = 'temp_' + Date.now() + '_' + Math.random();
    uploadedFiles.push({
        tempId: tempId,
        name: file.name,
        type: fileType,
        uploading: true,
        url: null,
        previewUrl: fileType === 'IMAGE' ? URL.createObjectURL(file) : null
    });
    renderUploadPreview();

    try {
        const response = await fetch('/merchant/api/ai/upload', {
            method: 'POST',
            body: formData
        });
        const result = await response.json();

        if (result.success && result.data) {
            // 更新文件信息
            const idx = uploadedFiles.findIndex(f => f.tempId === tempId);
            if (idx >= 0) {
                uploadedFiles[idx].uploading = false;
                uploadedFiles[idx].url = result.data.url;
                uploadedFiles[idx].contentType = result.data.contentType;
                uploadedFiles[idx].size = result.data.size;
            }
        } else {
            // 上传失败，移除
            uploadedFiles = uploadedFiles.filter(f => f.tempId !== tempId);
            alert('文件上传失败: ' + (result.message || '未知错误'));
        }
    } catch (error) {
        uploadedFiles = uploadedFiles.filter(f => f.tempId !== tempId);
        alert('文件上传失败: ' + error.message);
    }

    renderUploadPreview();
}

// 移除已上传的文件
function removeUploadedFile(tempId) {
    uploadedFiles = uploadedFiles.filter(f => f.tempId !== tempId);
    renderUploadPreview();
}

// 渲染上传预览
function renderUploadPreview() {
    const previewDiv = document.getElementById('uploadPreview');
    if (uploadedFiles.length === 0) {
        previewDiv.style.display = 'none';
        previewDiv.innerHTML = '';
        return;
    }

    previewDiv.style.display = 'flex';
    let html = '';
    uploadedFiles.forEach(file => {
        if (file.type === 'IMAGE' && file.previewUrl) {
            html += `
                <div class="upload-item">
                    <img src="${file.previewUrl}" alt="${file.name}">
                    ${file.uploading ? '<div style="position:absolute;inset:0;background:rgba(0,0,0,0.5);color:#fff;display:flex;align-items:center;justify-content:center;font-size:10px;">上传中...</div>' : ''}
                    <button class="remove-btn" onclick="removeUploadedFile('${file.tempId}')">×</button>
                    <div class="filename">${file.name}</div>
                </div>
            `;
        } else if (file.type === 'PDF') {
            html += `
                <div class="upload-item">
                    <div class="pdf-icon"><i class="fas fa-file-pdf"></i></div>
                    ${file.uploading ? '<div style="position:absolute;inset:0;background:rgba(0,0,0,0.5);color:#fff;display:flex;align-items:center;justify-content:center;font-size:10px;">上传中...</div>' : ''}
                    <button class="remove-btn" onclick="removeUploadedFile('${file.tempId}')">×</button>
                    <div class="filename">${file.name}</div>
                </div>
            `;
        }
    });
    previewDiv.innerHTML = html;
}

// ========== 发送消息 ==========

// 发送消息
async function sendMessage() {
    if (isSending) return;

    const input = document.getElementById('chatInput');
    const userInput = input.value.trim();

    // 检查是否有输入或文件
    if (!userInput && uploadedFiles.length === 0) {
        return;
    }

    // 检查是否有文件还在上传中
    const uploadingFiles = uploadedFiles.filter(f => f.uploading);
    if (uploadingFiles.length > 0) {
        alert('有文件正在上传中，请稍候...');
        return;
    }

    // 构建显示文本
    let displayText = userInput;
    if (uploadedFiles.length > 0) {
        const fileNames = uploadedFiles.map(f => f.name).join(', ');
        displayText = userInput ? userInput + '\n\n[附件: ' + fileNames + ']' : '[附件: ' + fileNames + ']';
    }

    // 清空输入框
    input.value = '';
    input.style.height = 'auto';

    // 移除空状态
    const emptyState = document.querySelector('.empty-state');
    if (emptyState) emptyState.remove();

    // 显示用户消息
    appendMessage('user', displayText);

    // 显示加载动画
    const loadingId = showLoading();

    isSending = true;
    document.getElementById('sendBtn').disabled = true;

    try {
        // 构建请求体
        const requestBody = {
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
        };

        // 添加图片URL
        const imageUrls = uploadedFiles.filter(f => f.type === 'IMAGE' && f.url).map(f => f.url);
        if (imageUrls.length > 0) {
            requestBody.imageUrls = imageUrls;
        }

        // 添加PDF URL
        const pdfUrls = uploadedFiles.filter(f => f.type === 'PDF' && f.url).map(f => f.url);
        if (pdfUrls.length > 0) {
            requestBody.pdfUrls = pdfUrls;
        }

        // 添加附件信息
        if (uploadedFiles.length > 0) {
            requestBody.attachments = uploadedFiles.map(f => ({
                name: f.name,
                type: f.type,
                url: f.url,
                size: f.size
            }));
        }

        // 调用后端接口
        const response = await fetch('/merchant/api/ai/chat', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(requestBody)
        });

        const result = await response.json();

        // 移除加载动画
        removeLoading(loadingId);

        if (result.success) {
            // 显示 AI 回复
            appendMessage('assistant', result.message);

            // 如果有确认卡片，显示确认卡片
            if (result.confirmCard) {
                appendConfirmCard(result.confirmCard, result.draftId, result.draftType);
            }

            // 如果有草稿，显示草稿卡片
            if (result.draftData && Object.keys(result.draftData).length > 0) {
                appendDraftCard(result.draftType, result.draftData, result.draftId);
            }

            // 如果有建议，显示建议按钮
            if (result.suggestions && result.suggestions.length > 0) {
                appendSuggestions(result.suggestions);
            }

            // 记录对话历史
            chatHistory.push({ role: 'user', content: displayText });
            chatHistory.push({ role: 'assistant', content: result.message });

            // 限制历史记录长度
            if (chatHistory.length > 20) {
                chatHistory = chatHistory.slice(-20);
            }

            // 清空已上传文件
            uploadedFiles = [];
            renderUploadPreview();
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

// ========== 确认卡片 ==========

// 追加确认卡片
function appendConfirmCard(confirmCard, draftId, draftType) {
    const messagesDiv = document.getElementById('chatMessages');
    const lastMsg = messagesDiv.lastElementChild;

    const card = document.createElement('div');
    card.className = 'draft-card';
    card.style.borderColor = '#667eea';
    card.style.borderWidth = '2px';

    let optionsHtml = '';
    if (confirmCard.options && confirmCard.options.length > 0) {
        confirmCard.options.forEach((opt, idx) => {
            optionsHtml += `
                <button class="btn ${idx === 0 ? 'btn-primary' : 'btn-outline'}"
                        onclick="handleConfirmOption('${draftType}', ${draftId}, '${opt.action}', this)">
                    ${opt.icon ? '<i class="' + opt.icon + ' me-1"></i>' : ''}${opt.label}
                </button>
            `;
        });
    }

    card.innerHTML = `
        <div class="draft-header">
            <span class="draft-title"><i class="fas fa-question-circle me-2"></i>${confirmCard.title || '请确认'}</span>
            <span class="draft-badge" style="background:#e0e7ff;color:#4338ca;">待确认</span>
        </div>
        <div style="padding:8px 0;font-size:13px;color:#666;line-height:1.8;">
            ${confirmCard.description || ''}
        </div>
        <div class="draft-actions">
            ${optionsHtml}
        </div>
    `;

    if (lastMsg && lastMsg.classList.contains('message')) {
        lastMsg.querySelector('.bubble').appendChild(card);
    } else {
        messagesDiv.appendChild(card);
    }

    scrollToBottom();
}

// 处理确认选项
function handleConfirmOption(draftType, draftId, action, btn) {
    // 禁用所有按钮
    const card = btn.closest('.draft-card');
    const buttons = card.querySelectorAll('.btn');
    buttons.forEach(b => b.disabled = true);

    // 显示处理中
    btn.innerHTML = '<i class="fas fa-spinner fa-spin me-1"></i>处理中...';

    setTimeout(() => {
        // 更新卡片状态
        const badge = card.querySelector('.draft-badge');
        if (badge) {
            badge.style.background = '#d1fae5';
            badge.style.color = '#065f46';
            badge.textContent = '已确认';
        }

        // 显示结果消息
        let resultMsg = '';
        if (action === 'confirm') {
            resultMsg = '✅ 已确认，草稿已提交审核，请在「草稿待办」中查看进度';
        } else if (action === 'edit') {
            resultMsg = '📝 请在草稿详情中修改信息';
        } else if (action === 'cancel') {
            resultMsg = '❌ 已取消，草稿已删除';
        } else {
            resultMsg = '已处理';
        }

        appendMessage('assistant', resultMsg);
    }, 1000);
}

// ========== 通用方法 ==========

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
        solution: '方案',
        batchNo: '批次号',
        totalCount: '商品数量',
        bizNo: '业务单号',
        bizType: '业务类型',
        warehouseName: '仓库名称',
        totalQuantity: '总数量'
    };
    return map[key] || key;
}

// 格式化草稿类型
function formatDraftType(type) {
    const map = {
        SALES_ORDER: '预开单草稿',
        ORDER_ASSIST: '预开单草稿',
        REFUND_COMPENSATE: '退款赔付草稿',
        MARKETING_ACTIVITY: '营销活动草稿',
        WAREHOUSE_INOUT: '仓库出入库草稿',
        WAREHOUSE: '仓库业务草稿',
        BATCH_GOODS: '商品批量上架草稿',
        PRODUCT_IMPORT: '商品上架草稿',
        BUG_TASK: 'Bug工单',
        CUSTOMER_SERVICE: '客服工单'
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
