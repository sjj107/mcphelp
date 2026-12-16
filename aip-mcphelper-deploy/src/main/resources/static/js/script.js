let currentPage = 1;
let pageSize = 10;
let total = 0;
let currentMcpFnInfo = null;
let currentDeployId = null;
let currentSyslogFnId = null;
let isSyslogFullscreen = false;
let isServerDetailFullscreen = false;
let maxTimeout = 300;
let sortField = 'createTime';
let sortOrder = 'desc';

const Toast = Swal.mixin({
    toast: true,
    position: 'top-end',
    showConfirmButton: false,
    timer: 3000,
    timerProgressBar: true,
    didOpen: (toast) => {
        toast.addEventListener('mouseenter', Swal.stopTimer);
        toast.addEventListener('mouseleave', Swal.resumeTimer);
    }
});

function showSuccess(message) {
    Toast.fire({
        icon: 'success',
        title: message
    });
}

function showError(message) {
    Swal.fire({
        icon: 'error',
        title: '错误',
        text: message,
        confirmButtonColor: '#3b82f6'
    });
}

function showWarning(message) {
    Swal.fire({
        icon: 'warning',
        title: '警告',
        text: message,
        confirmButtonColor: '#3b82f6'
    });
}

function showConfirm(title, text) {
    return Swal.fire({
        title: title,
        text: text,
        icon: 'warning',
        showCancelButton: true,
        reverseButtons: true,
        confirmButtonColor: '#3b82f6',
        cancelButtonColor: '#d1d5db',
        confirmButtonText: '确定',
        cancelButtonText: '取消'
    });
}

function copyToClipboard(text) {
    if (navigator.clipboard && window.isSecureContext) {
        return navigator.clipboard.writeText(text).then(() => {
            showSuccess('已复制到剪贴板');
        }).catch(err => {
            console.error('复制失败:', err);
            fallbackCopy(text);
        });
    } else {
        fallbackCopy(text);
    }
}

function fallbackCopy(text) {
    const textArea = document.createElement('textarea');
    textArea.value = text;
    textArea.style.position = 'fixed';
    textArea.style.left = '-9999px';
    textArea.style.top = '-9999px';
    document.body.appendChild(textArea);
    textArea.focus();
    textArea.select();
    try {
        const successful = document.execCommand('copy');
        if (successful) {
            showSuccess('已复制到剪贴板');
        } else {
            showError('复制失败，请手动复制');
        }
    } catch (err) {
        console.error('复制失败:', err);
        showError('复制失败，请手动复制');
    }
    document.body.removeChild(textArea);
}

function formatFileSize(bytes) {
    if (bytes === 0) return '0 Bytes';
    const k = 1024;
    const sizes = ['Bytes', 'KB', 'MB', 'GB'];
    const i = Math.floor(Math.log(bytes) / Math.log(k));
    return parseFloat((bytes / Math.pow(k, i)).toFixed(2)) + ' ' + sizes[i];
}

function timestampToDateTime(timestamp) {
    if (!timestamp || timestamp === 0) {
        return '-';
    }
    const date = new Date(timestamp * 1000);
    const year = date.getFullYear();
    const month = String(date.getMonth() + 1).padStart(2, '0');
    const day = String(date.getDate()).padStart(2, '0');
    const hours = String(date.getHours()).padStart(2, '0');
    const minutes = String(date.getMinutes()).padStart(2, '0');
    const seconds = String(date.getSeconds()).padStart(2, '0');
    return `${year}-${month}-${day} ${hours}:${minutes}:${seconds}`;
}

function serverTypeToDisplayName(type) {
    if (!type) {
        return '-';
    }
    switch (type) {
        case 'streamableHttp':
            return '可流式传输的HTTP';
        default:
            return type;
    }
}

window.onload = function() {
    loadConfig();
    loadFnList();
    document.getElementById('uploadBtn').addEventListener('click', openUploadModal);
    initSortHeaders();
};

function initSortHeaders() {
    document.querySelectorAll('th.sortable').forEach(th => {
        th.addEventListener('click', function() {
            const field = this.getAttribute('data-sort');
            if (sortField === field) {
                sortOrder = sortOrder === 'asc' ? 'desc' : 'asc';
            } else {
                sortField = field;
                sortOrder = 'desc';
            }
            currentPage = 1;
            updateSortIcons();
            loadFnList();
        });
    });
}

function updateSortIcons() {
    document.querySelectorAll('th.sortable').forEach(th => {
        const icon = th.querySelector('.sort-icon');
        th.classList.remove('sort-active');
        icon.classList.remove('fa-sort', 'fa-sort-up', 'fa-sort-down');
        icon.classList.add('fa-sort');
    });
    const activeTh = document.querySelector(`th.sortable[data-sort="${sortField}"]`);
    if (activeTh) {
        const icon = activeTh.querySelector('.sort-icon');
        activeTh.classList.add('sort-active');
        icon.classList.remove('fa-sort');
        icon.classList.add(sortOrder === 'asc' ? 'fa-sort-up' : 'fa-sort-down');
    }
}

function loadConfig() {
    axios.get('/mcp/config')
        .then(response => {
            if (response.data.code === 0) {
                const config = response.data.data;
                if (config.maxTimeout) {
                    maxTimeout = config.maxTimeout;
                }
            }
        })
        .catch(error => {
            console.error('加载配置失败:', error);
        });
}

function loadFnList() {
    const pageRequestDto = {
        pageNum: currentPage,
        pageSize: pageSize,
        sortField: sortField,
        sortOrder: sortOrder
    };
    
    axios.post('/mcp/fn/list', pageRequestDto)
        .then(response => {
            if (response.data.code === 0) {
                const data = response.data.data;
                total = data.total;
                renderFnList(data.list);
                renderPagination();
            } else {
                showError('加载MCP应用列表失败: ' + response.data.message);
            }
        })
        .catch(error => {
            console.error('加载MCP应用列表失败:', error);
            showError('加载MCP应用列表失败');
        });
}

let loadedServerData = {};

function renderFnList(items) {
    const tbody = document.getElementById('fnTableBody');
    tbody.innerHTML = '';
    loadedServerData = {};
    
    if (items.length === 0) {
        const row = document.createElement('tr');
        row.innerHTML = `<td colspan="13" class="px-4 py-8 text-center text-gray-400">暂无数据</td>`;
        tbody.appendChild(row);
        return;
    }
    
    items.forEach(item => {
        const row = document.createElement('tr');
        row.className = 'fn-row hover:bg-gray-50 transition-colors';
        row.setAttribute('data-fnid', item.fnId);
        const serversCount = item.metadataBean ? item.metadataBean.servers ? item.metadataBean.servers.length : 0 : 0;
        
        let status = 0;
        if (item.metadataBean && item.metadataBean.servers && item.metadataBean.servers.length > 0) {
            let hasError = false;
            let allUnknown = true;
            for (let server of item.metadataBean.servers) {
                if (server.status === 2) {
                    hasError = true;
                    break;
                }
                if (server.status !== 0) {
                    allUnknown = false;
                }
            }
            if (hasError) {
                status = 2;
            } else if (!allUnknown) {
                status = 1;
            } else {
                status = 0;
            }
        }
        
        let statusLabel, statusClasses;
        if (status === 1) {
            statusLabel = '正常';
            statusClasses = 'bg-green-50 text-green-600 border border-green-200';
        } else if (status === 2) {
            statusLabel = '异常';
            statusClasses = 'bg-red-50 text-red-500 border border-red-200';
        } else {
            statusLabel = '未知';
            statusClasses = 'bg-gray-100 text-gray-500 border border-gray-200';
        }
        
        row.innerHTML = `
            <td class="px-3 py-3 text-sm text-gray-800 nowrap-cell">${item.metadataBean?.name || '-'}</td>
            <td class="px-3 py-3 text-sm text-gray-600 nowrap-cell">${item.metadataBean?.version || '-'}</td>
            <td class="px-3 py-3 text-sm server-count-cell nowrap-cell"><a href="javascript:void(0)" data-fnid="${item.fnId}" class="server-list-link text-primary-500 hover:text-primary-600 hover:underline transition-colors inline-flex items-center gap-1">${serversCount}<i class="fas fa-chevron-down text-xs transition-transform duration-200 opacity-0 group-hover:opacity-100"></i></a></td>
            <td class="px-3 py-3 text-sm text-gray-600 nowrap-cell">${item.metadataBean?.author || '-'}</td>
            <td class="px-3 py-3 text-sm text-gray-600 nowrap-cell">${item.metadataBean?.organization || '-'}</td>
            <td class="px-3 py-3 text-sm text-gray-800 wrap-cell">${item.imageName}</td>
            <td class="px-3 py-3 text-sm text-gray-600 nowrap-cell">${item.memory} MB</td>
            <td class="px-3 py-3 text-sm text-gray-600 nowrap-cell">${item.timeout} 秒</td>
            <td class="px-3 py-3 text-sm text-gray-600 nowrap-cell">${item.idleTimeout} 秒</td>
            <td class="px-3 py-3 text-sm text-gray-500 nowrap-cell">${timestampToDateTime(item.createTime)}</td>
            <td class="px-3 py-3 text-sm text-gray-500 nowrap-cell">${timestampToDateTime(item.updateTime)}</td>
            <td class="px-3 py-3 status-cell"><span class="px-2 py-1 rounded-md text-xs font-medium ${statusClasses}">${statusLabel}</span></td>
            <td class="px-3 py-3 action-cell">
                <button data-fnid="${item.fnId}" class="log-btn px-3 py-1.5 text-sm bg-green-500 text-white rounded-lg hover:bg-green-400 transition-all mr-2">
                    <i class="fas fa-file-alt mr-1"></i>日志
                </button>
                <button data-fnid="${item.fnId}" class="edit-btn px-3 py-1.5 text-sm bg-primary-500 text-white rounded-lg hover:bg-primary-600 transition-all mr-2">
                    <i class="fas fa-edit mr-1"></i>编辑
                </button>
                <button data-fnid="${item.fnId}" class="delete-btn px-3 py-1.5 text-sm bg-red-500 text-white rounded-lg hover:bg-red-400 transition-all">
                    <i class="fas fa-trash mr-1"></i>删除
                </button>
            </td>
        `;
        tbody.appendChild(row);
        
        const expandRow = document.createElement('tr');
        expandRow.className = 'server-expand-row bg-gray-50';
        expandRow.setAttribute('data-fnid', item.fnId);
        expandRow.style.display = 'none';
        expandRow.innerHTML = `
            <td colspan="13" class="p-0">
                <div class="p-5 bg-gradient-to-b from-gray-50 to-white" id="server-expand-${item.fnId}">
                    <div class="text-center text-gray-400 py-6"><i class="fas fa-spinner fa-spin mr-2"></i>加载中...</div>
                </div>
            </td>
        `;
        tbody.appendChild(expandRow);
    });
    
    addEventListeners();
}

function addEventListeners() {
    document.querySelectorAll('.log-btn').forEach(btn => {
        btn.addEventListener('click', function() {
            const fnId = this.getAttribute('data-fnid');
            openSyslogModal(fnId);
        });
    });
    
    document.querySelectorAll('.edit-btn').forEach(btn => {
        btn.addEventListener('click', function() {
            const fnId = this.getAttribute('data-fnid');
            editMcpFn(fnId);
        });
    });
    
    document.querySelectorAll('.delete-btn').forEach(btn => {
        btn.addEventListener('click', function() {
            const fnId = this.getAttribute('data-fnid');
            deleteMcpFn(fnId);
        });
    });
    
    document.querySelectorAll('.server-list-link').forEach(link => {
        link.addEventListener('click', function(e) {
            e.preventDefault();
            const fnId = this.getAttribute('data-fnid');
            toggleServerList(fnId);
        });
    });
}

function renderPagination() {
    const pagination = document.getElementById('pagination');
    pagination.innerHTML = '';
    
    const totalPages = Math.ceil(total / pageSize);
    
    const prevBtn = document.createElement('button');
    prevBtn.textContent = '上一页';
    prevBtn.disabled = currentPage === 1;
    prevBtn.className = `px-4 py-2 text-sm font-medium rounded-lg transition-all ${currentPage === 1 ? 'bg-gray-100 text-gray-400 cursor-not-allowed' : 'bg-white border border-gray-300 text-gray-600 hover:border-primary-500 hover:text-primary-500'}`;
    prevBtn.onclick = function() {
        if (currentPage > 1) {
            currentPage--;
            loadFnList();
        }
    };
    pagination.appendChild(prevBtn);
    
    const pageInfo = document.createElement('span');
    pageInfo.textContent = `第 ${currentPage} 页，共 ${totalPages} 页`;
    pageInfo.className = 'text-sm text-gray-500';
    pagination.appendChild(pageInfo);
    
    const nextBtn = document.createElement('button');
    nextBtn.textContent = '下一页';
    nextBtn.disabled = currentPage === totalPages;
    nextBtn.className = `px-4 py-2 text-sm font-medium rounded-lg transition-all ${currentPage === totalPages ? 'bg-gray-100 text-gray-400 cursor-not-allowed' : 'bg-white border border-gray-300 text-gray-600 hover:border-primary-500 hover:text-primary-500'}`;
    nextBtn.onclick = function() {
        if (currentPage < totalPages) {
            currentPage++;
            loadFnList();
        }
    };
    pagination.appendChild(nextBtn);
}

function editMcpFn(fnId) {
    axios.get(`/mcp/fn/${fnId}`)
        .then(response => {
            if (response.data.code === 0) {
                const data = response.data.data;
                currentMcpFnInfo = data;
                document.getElementById('editFnId').value = data.fnId;
                document.getElementById('editMemory').value = data.memory;
                document.getElementById('editTimeout').value = data.timeout;
                document.getElementById('editTimeout').max = maxTimeout;
                document.getElementById('editIdleTimeout').value = data.idleTimeout;
                document.getElementById('editIdleTimeout').max = maxTimeout;
                
                // 加载配置项
                renderEditConfigItems(data.config || {});
                
                document.getElementById('editModal').classList.remove('hidden');
            } else {
                showError('获取MCP应用详情失败: ' + response.data.message);
            }
        })
        .catch(error => {
            console.error('获取MCP应用详情失败:', error);
            showError('获取MCP应用详情失败');
        });
}

function renderEditConfigItems(config) {
    const container = document.getElementById('editConfigItems');
    container.innerHTML = '';
    
    // 如果配置为空，显示一个空的配置项
    if (Object.keys(config).length === 0) {
        addEditConfigItem('', '');
    } else {
        // 渲染现有配置项
        for (const [key, value] of Object.entries(config)) {
            addEditConfigItem(key, value);
        }
    }
    
    // 添加"添加配置项"按钮的事件监听器
    const addBtn = document.getElementById('addEditConfigBtn');
    addBtn.onclick = function() {
        addEditConfigItem('', '');
    };
}

function addEditConfigItem(key, value) {
    const container = document.getElementById('editConfigItems');
    const configItem = document.createElement('div');
    configItem.className = 'config-item flex items-center gap-2';
    
    // 如果key存在，说明是已有配置，key设为只读
    const keyReadonly = key ? 'readonly' : '';
    const keyBgColor = key ? 'bg-gray-100' : 'bg-white';
    
    configItem.innerHTML = `
        <input type="text" class="config-key flex-1 px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-primary-500/20 focus:border-primary-500 ${keyBgColor} transition-all" placeholder="Key" value="${key}" ${keyReadonly}>
        <span class="text-gray-400 font-semibold text-sm flex-shrink-0">=</span>
        <input type="text" class="config-value flex-1 px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-primary-500/20 focus:border-primary-500 bg-white transition-all" placeholder="Value" value="${value}">
        <button type="button" class="remove-config-btn px-2.5 py-2 bg-red-500 text-white rounded-lg hover:bg-red-400 transition-all hover:scale-105 flex-shrink-0">
            <i class="fas fa-trash-alt"></i>
        </button>
    `;
    container.appendChild(configItem);
    
    // 添加删除按钮事件监听器
    const removeBtn = configItem.querySelector('.remove-config-btn');
    removeBtn.addEventListener('click', function() {
        configItem.remove();
    });
}

function saveMcpFn() {
    const fnId = document.getElementById('editFnId').value;
    const memoryInput = document.getElementById('editMemory');
    const timeoutInput = document.getElementById('editTimeout');
    const idleTimeoutInput = document.getElementById('editIdleTimeout');
    
    const memoryStr = memoryInput.value.trim();
    const timeoutStr = timeoutInput.value.trim();
    const idleTimeoutStr = idleTimeoutInput.value.trim();
    
    const memoryRegex = /^\d+$/;
    const timeoutRegex = /^\d+$/;
    const idleTimeoutRegex = /^\d+$/;
    
    if (!memoryRegex.test(memoryStr)) {
        showWarning('内存必须是整数');
        return;
    }
    
    if (!timeoutRegex.test(timeoutStr)) {
        showWarning('超时时间必须是整数');
        return;
    }
    
    if (!idleTimeoutRegex.test(idleTimeoutStr)) {
        showWarning('空闲时间必须是整数');
        return;
    }
    
    const memory = parseInt(memoryStr);
    const timeout = parseInt(timeoutStr);
    const idleTimeout = parseInt(idleTimeoutStr);
    
    if (memory < 0 || memory > 8192) {
        showWarning('内存必须是0-8192之间的整数');
        return;
    }
    
    if (timeout < 0 || timeout > maxTimeout) {
        showWarning(`超时时间必须是0-${maxTimeout}之间的整数`);
        return;
    }
    
    if (idleTimeout < 0 || idleTimeout > maxTimeout) {
        showWarning(`空闲时间必须是0-${maxTimeout}之间的整数`);
        return;
    }
    
    // 收集当前配置项（保持DOM里的添加顺序）
    const currentConfig = {};
    const configItems = document.querySelectorAll('#editConfigItems .config-item');
    configItems.forEach(item => {
        const keyInput = item.querySelector('.config-key');
        const valueInput = item.querySelector('.config-value');
        const key = keyInput.value.trim();
        const value = valueInput.value.trim();
        if (key) {
            currentConfig[key] = value;
        }
    });
    
    // 获取原有配置
    const originalConfig = currentMcpFnInfo.config || {};
    
    // 按当前界面顺序构建发送配置，并将被删除的配置项值设为空字符串（附加到最后）
    const configToSend = {};
    for (const key in currentConfig) {
        if (currentConfig.hasOwnProperty(key)) {
            configToSend[key] = currentConfig[key];
        }
    }
    for (const key in originalConfig) {
        if (originalConfig.hasOwnProperty(key) && !currentConfig.hasOwnProperty(key)) {
            // 这个配置项被删除了，设置为空字符串
            configToSend[key] = '';
        }
    }
    
    const mcpFnInfo = {
        ...currentMcpFnInfo,
        memory: memory,
        timeout: timeout,
        idleTimeout: idleTimeout,
        config: configToSend
    };
    
    axios.post('/mcp/fn/save', mcpFnInfo)
        .then(response => {
            if (response.data.code === 0) {
                showSuccess('保存成功');
                closeEditModal();
                loadFnList();
            } else {
                showError('保存失败: ' + response.data.message);
            }
        })
        .catch(error => {
            console.error('保存MCP应用失败:', error);
            showError('保存MCP应用失败');
        });
}

function closeEditModal() {
    document.getElementById('editModal').classList.add('hidden');
    currentMcpFnInfo = null;
}

async function deleteMcpFn(fnId) {
    const result = await showConfirm('确定要删除这个MCP应用吗？', '此操作不可恢复！');
    
    if (result.isConfirmed) {
        axios.delete(`/mcp/fn/${fnId}`)
            .then(response => {
                if (response.data.code === 0) {
                    showSuccess('删除成功');
                    loadFnList();
                } else {
                    showError('删除失败: ' + response.data.message);
                }
            })
            .catch(error => {
                console.error('删除MCP应用失败:', error);
                showError('删除MCP应用失败');
            });
    }
}

function toggleServerList(fnId) {
    const expandRow = document.querySelector(`.server-expand-row[data-fnid="${fnId}"]`);
    const link = document.querySelector(`.server-list-link[data-fnid="${fnId}"]`);
    const icon = link ? link.querySelector('i') : null;
    
    if (!expandRow) return;
    
    if (expandRow.style.display === 'none') {
        document.querySelectorAll('.server-expand-row').forEach(row => {
            row.style.display = 'none';
        });
        document.querySelectorAll('.server-list-link').forEach(l => {
            l.classList.remove('font-semibold', 'text-primary-600');
            const i = l.querySelector('i');
            if (i) {
                i.classList.remove('rotate-180', 'opacity-100');
                i.classList.add('opacity-0', 'group-hover:opacity-100');
            }
        });
        
        expandRow.style.display = 'table-row';
        link.classList.add('font-semibold', 'text-primary-600');
        if (icon) {
            icon.classList.add('rotate-180', 'opacity-100');
            icon.classList.remove('opacity-0', 'group-hover:opacity-100');
        }
        
        if (loadedServerData[fnId]) {
            renderServerListInline(fnId, loadedServerData[fnId]);
        } else {
            loadServerList(fnId);
        }
    } else {
        expandRow.style.display = 'none';
        link.classList.remove('font-semibold', 'text-primary-600');
        if (icon) {
            icon.classList.remove('rotate-180', 'opacity-100');
            icon.classList.add('opacity-0', 'group-hover:opacity-100');
        }
    }
}

function loadServerList(fnId) {
    const content = document.getElementById(`server-expand-${fnId}`);
    if (!content) return;
    
    content.innerHTML = '<div class="text-center text-gray-400 py-6"><i class="fas fa-spinner fa-spin mr-2"></i>加载中...</div>';
    
    axios.get(`/mcp/fn/${fnId}`)
        .then(response => {
            if (response.data.code === 0) {
                const data = response.data.data;
                const servers = data.metadataBean ? data.metadataBean.servers : [];
                loadedServerData[fnId] = servers;
                renderServerListInline(fnId, servers);
            } else {
                content.innerHTML = `<div class="text-center text-red-500 py-6">加载失败: ${response.data.message}</div>`;
            }
        })
        .catch(error => {
            console.error('获取MCP应用详情失败:', error);
            content.innerHTML = '<div class="text-center text-red-500 py-6">加载失败</div>';
        });
}

function renderServerListInline(fnId, servers) {
    const content = document.getElementById(`server-expand-${fnId}`);
    if (!content) return;
    
    if (servers.length === 0) {
        content.innerHTML = '<div class="text-center text-gray-400 py-6">暂无MCP Server</div>';
        return;
    }
    
    let html = `
        <div class="rounded-lg shadow-sm">
            <table class="w-full">
                <thead class="bg-primary-50">
                    <tr>
                        <th class="px-3 py-3 text-left text-xs font-semibold text-primary-600 uppercase nowrap-cell">MCP Server名称</th>
                        <th class="px-3 py-3 text-left text-xs font-semibold text-primary-600 uppercase nowrap-cell">版本</th>
                        <th class="px-3 py-3 text-left text-xs font-semibold text-primary-600 uppercase whitespace-normal break-words desc-cell">描述</th>
                        <th class="px-3 py-3 text-left text-xs font-semibold text-primary-600 uppercase whitespace-normal break-words">类型</th>
                        <th class="px-3 py-3 text-left text-xs font-semibold text-primary-600 uppercase whitespace-normal break-words url-cell w-1/3">URL</th>
                        <th class="px-3 py-3 text-left text-xs font-semibold text-primary-600 uppercase status-cell">状态</th>
                        <th class="px-3 py-3 text-left text-xs font-semibold text-primary-600 uppercase action-cell">操作</th>
                    </tr>
                </thead>
                <tbody class="divide-y divide-gray-100 bg-white">
    `;
    
    servers.forEach(server => {
        const url = server.deployUrl || '-';
        const serverStatus = server.status || 0;
        let serverStatusLabel, serverStatusClasses;
        if (serverStatus === 1) {
            serverStatusLabel = '正常';
            serverStatusClasses = 'bg-green-50 text-green-600 border border-green-200';
        } else if (serverStatus === 2) {
            serverStatusLabel = '异常';
            serverStatusClasses = 'bg-red-50 text-red-500 border border-red-200';
        } else {
            serverStatusLabel = '未知';
            serverStatusClasses = 'bg-gray-100 text-gray-500 border border-gray-200';
        }
        html += `
            <tr class="hover:bg-gray-50 transition-colors">
                <td class="px-3 py-3 text-sm text-gray-800 nowrap-cell">${server.name}</td>
                <td class="px-3 py-3 text-sm text-gray-600 nowrap-cell">${server.version || '-'}</td>
                <td class="px-3 py-3 text-sm text-gray-500 whitespace-normal break-words desc-cell">${server.description || '-'}</td>
                <td class="px-3 py-3 text-sm text-gray-600 whitespace-normal break-words">${serverTypeToDisplayName(server.type)}</td>
                <td class="px-3 py-3 text-sm whitespace-normal break-words url-cell">
                    <div class="flex items-start group">
                        <span class="text-gray-800 text-xs break-all" style="word-break: break-all;">${url}</span>
                        ${url !== '-' ? `<button class="copy-btn opacity-0 group-hover:opacity-100 ml-1 px-1.5 py-0.5 text-xs border border-gray-300 rounded hover:border-primary-500 hover:text-primary-500 transition-all flex-shrink-0 bg-white" data-url="${url}" title="复制URL"><i class="fas fa-copy"></i></button>` : ''}
                    </div>
                </td>
                <td class="px-3 py-3 status-cell"><span class="px-2 py-1 rounded-md text-xs font-medium ${serverStatusClasses}">${serverStatusLabel}</span></td>
                <td class="px-3 py-3 action-cell">
                    <button data-fnid="${fnId}" data-mcpid="${server.mcpId || '-'}" class="server-detail-btn-inline px-3 py-1.5 text-sm bg-primary-500 text-white rounded-lg hover:bg-primary-600 transition-all">
                        详情
                    </button>
                </td>
            </tr>
        `;
    });
    
    html += `
                </tbody>
            </table>
        </div>
    `;
    
    content.innerHTML = html;
    
    content.querySelectorAll('.server-detail-btn-inline').forEach(btn => {
        btn.addEventListener('click', function() {
            const fnId = this.getAttribute('data-fnid');
            const mcpId = this.getAttribute('data-mcpid');
            
            if (mcpId === '-' || !mcpId) {
                showWarning('MCP ID无效，无法查看详情');
                return;
            }
            
            showServerDetail(fnId, mcpId);
        });
    });
    
    content.querySelectorAll('.copy-btn').forEach(btn => {
        btn.addEventListener('click', function() {
            const url = this.getAttribute('data-url');
            copyToClipboard(url);
        });
    });
}

function showServerDetail(fnId, mcpId) {
    axios.get(`/mcp/schema/${fnId}/${mcpId}`)
        .then(response => {
            if (response.data.code === 0) {
                const schemaInfo = response.data.data;
                renderServerDetail(schemaInfo, fnId, mcpId);
                document.getElementById('serverDetailModal').classList.remove('hidden');
            } else {
                showError('获取MCP Schema信息失败: ' + response.data.message);
            }
        })
        .catch(error => {
            console.error('获取MCP Schema信息失败:', error);
            showError('获取MCP Schema信息失败');
        });
}

function renderServerDetail(schemaInfo, fnId, mcpId) {
    const content = document.getElementById('serverDetailContent');
    content.innerHTML = '';
    
    const tools = schemaInfo.tools || [];
    const prompts = schemaInfo.prompts || [];
    const resources = schemaInfo.resources || [];
    
    const tabContainer = document.createElement('div');
    tabContainer.className = 'space-y-4';
    
    const tabHeader = document.createElement('div');
    tabHeader.className = 'flex border-b border-gray-200 gap-1';
    
    const tabContents = document.createElement('div');
    tabContents.className = 'space-y-3';
    
    const tabs = [
        { id: 'tools', label: '工具', count: tools.length, data: tools },
        { id: 'prompts', label: '提示', count: prompts.length, data: prompts },
        { id: 'resources', label: '资源', count: resources.length, data: resources }
    ];
    
    tabs.forEach((tab, index) => {
        const tabBtn = document.createElement('button');
        tabBtn.className = `tab-btn px-5 py-2.5 text-sm font-medium rounded-t-lg transition-all ${index === 0 ? 'text-primary-600 bg-primary-50 border-b-2 border-primary-500' : 'text-gray-500 hover:text-primary-500 hover:bg-gray-50'}`;
        tabBtn.setAttribute('data-tab', tab.id);
        tabBtn.innerHTML = `${tab.label} <span class="text-xs text-gray-400 ml-1">(${tab.count})</span>`;
        tabBtn.addEventListener('click', function() {
            document.querySelectorAll('.tab-btn').forEach(b => {
                b.className = 'tab-btn px-5 py-2.5 text-sm font-medium rounded-t-lg transition-all text-gray-500 hover:text-primary-500 hover:bg-gray-50';
            });
            document.querySelectorAll('.tab-content').forEach(c => c.classList.add('hidden'));
            this.className = 'tab-btn px-5 py-2.5 text-sm font-medium rounded-t-lg transition-all text-primary-600 bg-primary-50 border-b-2 border-primary-500';
            document.getElementById(`tab-${tab.id}`).classList.remove('hidden');
        });
        tabHeader.appendChild(tabBtn);
        
        const tabContent = document.createElement('div');
        tabContent.className = `tab-content ${index === 0 ? '' : 'hidden'}`;
        tabContent.id = `tab-${tab.id}`;
        
        if (tab.id === 'tools') {
            tabContent.appendChild(renderToolsList(tab.data, fnId, mcpId));
        } else if (tab.id === 'prompts') {
            tabContent.appendChild(renderPromptsList(tab.data));
        } else if (tab.id === 'resources') {
            tabContent.appendChild(renderResourcesList(tab.data));
        }
        
        tabContents.appendChild(tabContent);
    });
    
    tabContainer.appendChild(tabHeader);
    tabContainer.appendChild(tabContents);
    content.appendChild(tabContainer);
}

function renderToolsList(tools, fnId, mcpId) {
    const wrapper = document.createElement('div');
    wrapper.className = 'pr-2 space-y-3';
    
    if (tools.length === 0) {
        wrapper.innerHTML = '<div class="text-center text-gray-400 py-10 bg-gray-50 rounded-lg">暂无工具</div>';
        return wrapper;
    }
    
    tools.forEach(tool => {
        const item = document.createElement('div');
        item.className = 'border border-gray-200 rounded-lg overflow-hidden hover:shadow-md transition-shadow';
        
        const header = document.createElement('div');
        header.className = 'px-4 py-3 bg-gray-50 cursor-pointer flex justify-between items-center hover:bg-primary-50 transition-colors';
        
        const headerContent = document.createElement('div');
        headerContent.className = 'flex-1';
        const itemName = document.createElement('h4');
        itemName.className = 'text-sm font-semibold text-gray-800';
        itemName.textContent = tool.name;
        headerContent.appendChild(itemName);
        
        if (tool.description) {
            const itemDesc = document.createElement('p');
            itemDesc.className = 'text-xs text-gray-500 mt-1';
            itemDesc.textContent = tool.description;
            headerContent.appendChild(itemDesc);
        }
        
        const actionArea = document.createElement('div');
        actionArea.className = 'flex items-center gap-3 ml-4';
        
        const invokeBtn = document.createElement('button');
        invokeBtn.className = 'px-3 py-1.5 text-xs bg-primary-500 text-white rounded hover:bg-primary-600 transition-colors';
        invokeBtn.innerHTML = '<i class="fas fa-play mr-1"></i>调用';
        invokeBtn.onclick = function(e) {
            e.stopPropagation();
            toggleInvokeForm(itemContent, tool, fnId, mcpId);
        };
        actionArea.appendChild(invokeBtn);
        
        const expandIcon = document.createElement('div');
        expandIcon.className = 'text-gray-400 text-xs transition-transform duration-200';
        expandIcon.innerHTML = '<i class="fas fa-chevron-down"></i>';
        actionArea.appendChild(expandIcon);
        
        header.appendChild(headerContent);
        header.appendChild(actionArea);
        
        const itemContent = document.createElement('div');
        itemContent.className = 'hidden bg-white border-t border-gray-100';
        
        const schemaArea = document.createElement('div');
        schemaArea.className = 'schema-area';
        if (tool.inputSchema && tool.inputSchema.properties) {
            const paramList = document.createElement('div');
            paramList.className = 'divide-y divide-gray-100';
            
            const properties = tool.inputSchema.properties;
            const required = tool.inputSchema.required || [];
            
            for (const paramName in properties) {
                if (properties.hasOwnProperty(paramName)) {
                    const param = properties[paramName];
                    const paramItem = document.createElement('div');
                    paramItem.className = 'px-4 py-3 flex items-start gap-4 hover:bg-gray-50 transition-colors';
                    const isRequired = required.includes(paramName) ? ' *' : '';
                    
                    paramItem.innerHTML = `
                        <div class="text-sm font-medium text-gray-800">${paramName}<span class="text-red-500">${isRequired}</span></div>
                        <div class="text-xs text-gray-500 px-2 py-0.5 bg-primary-50 rounded">${param.type || '-'}</div>
                        <div class="text-sm text-gray-600 flex-1">${param.description || '-'}</div>
                    `;
                    paramList.appendChild(paramItem);
                }
            }
            schemaArea.appendChild(paramList);
        } else {
            const paramList = document.createElement('div');
            paramList.className = 'px-4 py-3 text-sm text-gray-400';
            paramList.textContent = '无参数';
            schemaArea.appendChild(paramList);
        }
        itemContent.appendChild(schemaArea);
        
        // 调用表单区域
        const invokeArea = document.createElement('div');
        invokeArea.className = 'invoke-area hidden border-t border-gray-100 p-4 bg-gray-50';
        itemContent.appendChild(invokeArea);
        
        item.appendChild(header);
        item.appendChild(itemContent);
        wrapper.appendChild(item);
        
        header.addEventListener('click', function() {
            itemContent.classList.toggle('hidden');
            expandIcon.querySelector('i').classList.toggle('rotate-180');
        });
    });
    
    return wrapper;
}

function toggleInvokeForm(itemContent, tool, fnId, mcpId) {
    // 展开内容区域
    itemContent.classList.remove('hidden');
    const header = itemContent.previousElementSibling;
    header.querySelector('.fa-chevron-down').classList.add('rotate-180');
    
    const schemaArea = itemContent.querySelector('.schema-area');
    const invokeArea = itemContent.querySelector('.invoke-area');
    
    if (!invokeArea.classList.contains('hidden')) {
        return; // 已经显示
    }
    
    schemaArea.classList.add('hidden');
    invokeArea.classList.remove('hidden');
    invokeArea.innerHTML = '';
    
    const formTitle = document.createElement('h5');
    formTitle.className = 'text-sm font-semibold text-gray-700 mb-3';
    formTitle.textContent = '输入参数';
    invokeArea.appendChild(formTitle);
    
    const form = document.createElement('form');
    form.className = 'space-y-3';
    
    const inputs = {};
    if (tool.inputSchema && tool.inputSchema.properties) {
        const properties = tool.inputSchema.properties;
        const required = tool.inputSchema.required || [];
        
        for (const paramName in properties) {
            if (properties.hasOwnProperty(paramName)) {
                const param = properties[paramName];
                const isRequired = required.includes(paramName);
                
                const formGroup = document.createElement('div');
                
                const label = document.createElement('label');
                label.className = 'block text-xs font-medium text-gray-600 mb-1';
                label.innerHTML = `${paramName} ${isRequired ? '<span class="text-red-500">*</span>' : ''} <span class="text-gray-400 font-normal ml-1">(${param.type || 'string'})</span>`;
                formGroup.appendChild(label);
                
                let input;
                if (param.type === 'boolean') {
                    input = document.createElement('select');
                    input.className = 'w-full px-3 py-2 border border-gray-300 rounded text-sm focus:outline-none focus:border-primary-500';
                    input.innerHTML = '<option value="">未选择</option><option value="true">True</option><option value="false">False</option>';
                    if (isRequired) input.required = true;
                } else if (param.type === 'number' || param.type === 'integer') {
                    input = document.createElement('input');
                    input.type = 'number';
                    input.className = 'w-full px-3 py-2 border border-gray-300 rounded text-sm focus:outline-none focus:border-primary-500';
                    input.placeholder = param.description || '';
                    if (isRequired) input.required = true;
                } else {
                    input = document.createElement('textarea');
                    input.rows = 2;
                    input.className = 'w-full px-3 py-2 border border-gray-300 rounded text-sm focus:outline-none focus:border-primary-500';
                    input.placeholder = param.description || '';
                    if (isRequired) input.required = true;
                }
                
                formGroup.appendChild(input);
                form.appendChild(formGroup);
                inputs[paramName] = { element: input, type: param.type };
            }
        }
    } else {
        const noParam = document.createElement('div');
        noParam.className = 'text-sm text-gray-500 py-2';
        noParam.textContent = '此工具不需要参数。';
        form.appendChild(noParam);
    }
    
    const btnGroup = document.createElement('div');
    btnGroup.className = 'flex justify-end gap-2 pt-2';
    
    const cancelBtn = document.createElement('button');
    cancelBtn.type = 'button';
    cancelBtn.className = 'px-4 py-2 text-sm border border-gray-300 rounded hover:bg-gray-100 transition-colors';
    cancelBtn.textContent = '取消';
    cancelBtn.onclick = function() {
        invokeArea.classList.add('hidden');
        schemaArea.classList.remove('hidden');
        resultArea.classList.add('hidden');
    };
    btnGroup.appendChild(cancelBtn);
    
    const submitBtn = document.createElement('button');
    submitBtn.type = 'submit';
    submitBtn.className = 'px-4 py-2 text-sm bg-green-500 text-white rounded hover:bg-green-600 transition-colors flex items-center gap-1';
    submitBtn.innerHTML = '<i class="fas fa-play"></i> 执行';
    btnGroup.appendChild(submitBtn);
    
    form.appendChild(btnGroup);
    invokeArea.appendChild(form);
    
    const resultArea = document.createElement('div');
    resultArea.className = 'hidden mt-4 p-3 bg-gray-800 text-green-400 rounded-lg font-mono text-xs overflow-x-auto whitespace-pre-wrap break-words max-h-60 overflow-y-auto';
    invokeArea.appendChild(resultArea);
    
    form.onsubmit = function(e) {
        e.preventDefault();
        
        const args = {};
        for (const key in inputs) {
            const inputDef = inputs[key];
            const val = inputDef.element.value;
            if (val !== '') {
                if (inputDef.type === 'boolean') {
                    args[key] = val === 'true';
                } else if (inputDef.type === 'number' || inputDef.type === 'integer') {
                    args[key] = Number(val);
                } else {
                    args[key] = val;
                }
            }
        }
        
        submitBtn.disabled = true;
        submitBtn.innerHTML = '<i class="fas fa-spinner fa-spin"></i> 执行中...';
        resultArea.classList.remove('hidden');
        resultArea.textContent = '正在调用...';
        
        axios.post(`/mcp/tool/call/${fnId}/${mcpId}/${tool.name}`, args)
            .then(response => {
                submitBtn.disabled = false;
                submitBtn.innerHTML = '<i class="fas fa-play"></i> 执行';
                
                if (response.data.code === 0) {
                    const callResult = response.data.data;
                    let resultText = '';
                    if (callResult && callResult.content) {
                        callResult.content.forEach(c => {
                            if (c.text) {
                                resultText += c.text + '\n';
                            }
                        });
                    }
                    if (!resultText) {
                        resultText = JSON.stringify(callResult, null, 2);
                    }
                    resultArea.textContent = resultText;
                    if (callResult && callResult.isError) {
                        resultArea.classList.replace('text-green-400', 'text-red-400');
                    } else {
                        resultArea.classList.replace('text-red-400', 'text-green-400');
                    }
                } else {
                    resultArea.classList.replace('text-green-400', 'text-red-400');
                    resultArea.textContent = '调用失败: ' + response.data.message;
                }
            })
            .catch(error => {
                submitBtn.disabled = false;
                submitBtn.innerHTML = '<i class="fas fa-play"></i> 执行';
                resultArea.classList.replace('text-green-400', 'text-red-400');
                resultArea.textContent = '请求异常: ' + error.message;
            });
    };
}

function renderPromptsList(prompts) {
    const wrapper = document.createElement('div');
    wrapper.className = 'pr-2 space-y-3';
    
    if (prompts.length === 0) {
        wrapper.innerHTML = '<div class="text-center text-gray-400 py-10 bg-gray-50 rounded-lg">暂无提示</div>';
        return wrapper;
    }
    
    prompts.forEach(prompt => {
        const item = document.createElement('div');
        item.className = 'border border-gray-200 rounded-lg overflow-hidden hover:shadow-md transition-shadow';
        
        const header = document.createElement('div');
        header.className = 'px-4 py-3 bg-gray-50 cursor-pointer flex justify-between items-center hover:bg-primary-50 transition-colors';
        
        const headerContent = document.createElement('div');
        const itemName = document.createElement('h4');
        itemName.className = 'text-sm font-semibold text-gray-800';
        itemName.textContent = prompt.name;
        headerContent.appendChild(itemName);
        
        if (prompt.description) {
            const itemDesc = document.createElement('p');
            itemDesc.className = 'text-xs text-gray-500 mt-1';
            itemDesc.textContent = prompt.description;
            headerContent.appendChild(itemDesc);
        }
        
        const expandIcon = document.createElement('div');
        expandIcon.className = 'text-gray-400 text-xs transition-transform duration-200';
        expandIcon.innerHTML = '<i class="fas fa-chevron-down"></i>';
        
        header.appendChild(headerContent);
        header.appendChild(expandIcon);
        
        const itemContent = document.createElement('div');
        itemContent.className = 'hidden bg-white border-t border-gray-100 p-4 space-y-3';
        
        if (prompt.title) {
            const infoItem = document.createElement('div');
            infoItem.className = 'flex text-sm';
            infoItem.innerHTML = `<span class="text-gray-400 w-20 flex-shrink-0">标题:</span><span class="text-gray-800">${prompt.title}</span>`;
            itemContent.appendChild(infoItem);
        }
        
        if (prompt.arguments && prompt.arguments.length > 0) {
            const argsTitle = document.createElement('div');
            argsTitle.className = 'text-xs font-semibold text-gray-500 uppercase tracking-wider pt-2 border-t border-gray-100';
            argsTitle.textContent = '参数列表';
            itemContent.appendChild(argsTitle);
            
            prompt.arguments.forEach(arg => {
                const argItem = document.createElement('div');
                argItem.className = 'flex items-start gap-4 py-2';
                const isRequired = arg.required ? ' *' : '';
                argItem.innerHTML = `
                    <div class="text-sm font-medium text-gray-800">${arg.name || '-'}<span class="text-red-500">${isRequired}</span></div>
                    <div class="text-xs text-gray-500 px-2 py-0.5 bg-primary-50 rounded">${arg.type || '-'}</div>
                    <div class="text-sm text-gray-600 flex-1">${arg.description || '-'}</div>
                `;
                itemContent.appendChild(argItem);
            });
        } else {
            const noArgs = document.createElement('div');
            noArgs.className = 'flex text-sm';
            noArgs.innerHTML = `<span class="text-gray-400 w-20 flex-shrink-0">参数:</span><span class="text-gray-800">无参数</span>`;
            itemContent.appendChild(noArgs);
        }
        
        item.appendChild(header);
        item.appendChild(itemContent);
        wrapper.appendChild(item);
        
        header.addEventListener('click', function() {
            itemContent.classList.toggle('hidden');
            expandIcon.querySelector('i').classList.toggle('rotate-180');
        });
    });
    
    return wrapper;
}

function renderResourcesList(resources) {
    const wrapper = document.createElement('div');
    wrapper.className = 'pr-2 space-y-3';
    
    if (resources.length === 0) {
        wrapper.innerHTML = '<div class="text-center text-gray-400 py-10 bg-gray-50 rounded-lg">暂无资源</div>';
        return wrapper;
    }
    
    resources.forEach(resource => {
        const item = document.createElement('div');
        item.className = 'border border-gray-200 rounded-lg overflow-hidden hover:shadow-md transition-shadow';
        
        const header = document.createElement('div');
        header.className = 'px-4 py-3 bg-gray-50 cursor-pointer flex justify-between items-center hover:bg-primary-50 transition-colors';
        
        const headerContent = document.createElement('div');
        const itemName = document.createElement('h4');
        itemName.className = 'text-sm font-semibold text-gray-800';
        itemName.textContent = resource.name || resource.uri;
        headerContent.appendChild(itemName);
        
        if (resource.description) {
            const itemDesc = document.createElement('p');
            itemDesc.className = 'text-xs text-gray-500 mt-1';
            itemDesc.textContent = resource.description;
            headerContent.appendChild(itemDesc);
        }
        
        const expandIcon = document.createElement('div');
        expandIcon.className = 'text-gray-400 text-xs transition-transform duration-200';
        expandIcon.innerHTML = '<i class="fas fa-chevron-down"></i>';
        
        header.appendChild(headerContent);
        header.appendChild(expandIcon);
        
        const itemContent = document.createElement('div');
        itemContent.className = 'hidden bg-white border-t border-gray-100 p-4 space-y-2';
        
        if (resource.uri) {
            const infoItem = document.createElement('div');
            infoItem.className = 'flex text-sm';
            infoItem.innerHTML = `<span class="text-gray-400 w-24 flex-shrink-0">URI:</span><span class="text-gray-800 break-all">${resource.uri}</span>`;
            itemContent.appendChild(infoItem);
        }
        
        if (resource.title) {
            const infoItem = document.createElement('div');
            infoItem.className = 'flex text-sm';
            infoItem.innerHTML = `<span class="text-gray-400 w-24 flex-shrink-0">标题:</span><span class="text-gray-800">${resource.title}</span>`;
            itemContent.appendChild(infoItem);
        }
        
        if (resource.mimeType) {
            const infoItem = document.createElement('div');
            infoItem.className = 'flex text-sm';
            infoItem.innerHTML = `<span class="text-gray-400 w-24 flex-shrink-0">MIME类型:</span><span class="text-gray-800">${resource.mimeType}</span>`;
            itemContent.appendChild(infoItem);
        }
        
        item.appendChild(header);
        item.appendChild(itemContent);
        wrapper.appendChild(item);
        
        header.addEventListener('click', function() {
            itemContent.classList.toggle('hidden');
            expandIcon.querySelector('i').classList.toggle('rotate-180');
        });
    });
    
    return wrapper;
}

function closeServerDetailModal() {
    document.getElementById('serverDetailModal').classList.add('hidden');
    
    if (isServerDetailFullscreen) {
        const dialog = document.getElementById('serverDetailDialog');
        const btn = document.getElementById('serverDetailFullscreenBtn');
        const icon = btn.querySelector('i');
        dialog.classList.add('w-[95%]', 'max-w-6xl', 'min-h-[60vh]', 'max-h-[95vh]', 'rounded-xl');
        dialog.classList.remove('w-full', 'h-full', 'max-w-none', 'rounded-none');
        icon.classList.remove('fa-compress');
        icon.classList.add('fa-expand');
        isServerDetailFullscreen = false;
    }
}

function toggleServerDetailFullscreen() {
    const dialog = document.getElementById('serverDetailDialog');
    const btn = document.getElementById('serverDetailFullscreenBtn');
    const icon = btn.querySelector('i');
    
    if (!isServerDetailFullscreen) {
        dialog.classList.remove('w-[95%]', 'max-w-6xl', 'min-h-[60vh]', 'max-h-[95vh]', 'rounded-xl');
        dialog.classList.add('w-full', 'h-full', 'max-w-none', 'rounded-none');
        icon.classList.remove('fa-expand');
        icon.classList.add('fa-compress');
        isServerDetailFullscreen = true;
    } else {
        dialog.classList.add('w-[95%]', 'max-w-6xl', 'min-h-[60vh]', 'max-h-[95vh]', 'rounded-xl');
        dialog.classList.remove('w-full', 'h-full', 'max-w-none', 'rounded-none');
        icon.classList.remove('fa-compress');
        icon.classList.add('fa-expand');
        isServerDetailFullscreen = false;
    }
}

function openUploadModal() {
    document.getElementById('uploadModal').classList.remove('hidden');
    document.getElementById('mcpFile').value = '';
    const dropzone = document.getElementById('dropzone');
    const filePreview = document.getElementById('filePreview');
    dropzone.classList.remove('hidden');
    filePreview.classList.add('hidden');
    
    const uploadMemory = document.getElementById('uploadMemory');
    const uploadTimeout = document.getElementById('uploadTimeout');
    const uploadIdleTime = document.getElementById('uploadIdleTime');
    if (uploadMemory) uploadMemory.value = '';
    if (uploadTimeout) {
        uploadTimeout.value = '';
        uploadTimeout.max = maxTimeout;
    }
    if (uploadIdleTime) {
        uploadIdleTime.value = '';
        uploadIdleTime.max = maxTimeout;
    }

    const configItems = document.getElementById('configItems');
    configItems.innerHTML = `
        <div class="config-item flex items-center gap-2">
            <input type="text" class="config-key flex-1 px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-primary-500/20 focus:border-primary-500 bg-gray-50 focus:bg-white transition-all" placeholder="Key">
            <span class="text-gray-400 font-semibold text-sm flex-shrink-0">=</span>
            <input type="text" class="config-value flex-1 px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-primary-500/20 focus:border-primary-500 bg-gray-50 focus:bg-white transition-all" placeholder="Value">
            <button type="button" class="remove-config-btn px-2.5 py-2 bg-red-500 text-white rounded-lg hover:bg-red-400 transition-all hover:scale-105 flex-shrink-0">
                <i class="fas fa-trash-alt"></i>
            </button>
        </div>
    `;
    addConfigItemEventListeners();
    initDropzone();

    // 资源参数不在此预填：留空表示沿用上一次配置（升级场景）或平台默认值（首次上传），
    // 由后端在部署时回退。仅当用户输入值后才覆盖。
}

let dropzoneInitialized = false;

function initDropzone() {
    if (dropzoneInitialized) {
        return;
    }
    dropzoneInitialized = true;
    
    const dropzone = document.getElementById('dropzone');
    const fileInput = document.getElementById('mcpFile');
    const filePreview = document.getElementById('filePreview');
    
    dropzone.addEventListener('click', () => {
        fileInput.click();
    });
    
    dropzone.addEventListener('dragover', (e) => {
        e.preventDefault();
        dropzone.classList.add('drag-over');
    });
    
    dropzone.addEventListener('dragleave', (e) => {
        e.preventDefault();
        dropzone.classList.remove('drag-over');
    });
    
    dropzone.addEventListener('drop', (e) => {
        e.preventDefault();
        dropzone.classList.remove('drag-over');
        const files = e.dataTransfer.files;
        if (files.length > 0) {
            const file = files[0];
            if (file.name.endsWith('.zip')) {
                fileInput.files = files;
                showFilePreview(file);
            } else {
                showWarning('请选择 .zip 格式的文件');
            }
        }
    });
    
    fileInput.addEventListener('change', (e) => {
        if (e.target.files.length > 0) {
            showFilePreview(e.target.files[0]);
        }
    });
    
    document.getElementById('removeFileBtn').addEventListener('click', () => {
        fileInput.value = '';
        dropzone.classList.remove('hidden');
        filePreview.classList.add('hidden');
    });
}

function showFilePreview(file) {
    const dropzone = document.getElementById('dropzone');
    const filePreview = document.getElementById('filePreview');
    const fileName = document.getElementById('fileName');
    const fileSize = document.getElementById('fileSize');
    
    fileName.textContent = file.name;
    fileSize.textContent = formatFileSize(file.size);
    
    dropzone.classList.add('hidden');
    filePreview.classList.remove('hidden');
    
    previewConfigFromFile(file);
}

function previewConfigFromFile(file) {
    const configItems = document.getElementById('configItems');
    configItems.innerHTML = '<div class="text-center text-gray-400 py-4"><i class="fas fa-spinner fa-spin mr-2"></i>正在读取配置项...</div>';
    
    const formData = new FormData();
    formData.append('file', file);
    
    axios.post('/mcp/deploy/preview-config', formData, {
        headers: {
            'Content-Type': 'multipart/form-data'
        }
    })
    .then(response => {
        if (response.data.code === 0) {
            // 后端返回配置项数组（[{key, value}, ...]）
            const configs = Array.isArray(response.data.data) ? response.data.data : [];
            renderConfigItems(configs);
        } else {
            configItems.innerHTML = `
                <div class="config-item flex items-center gap-2">
                    <input type="text" class="config-key flex-1 px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-primary-500/20 focus:border-primary-500 bg-gray-50 focus:bg-white transition-all" placeholder="Key">
                    <span class="text-gray-400 font-semibold text-sm flex-shrink-0">=</span>
                    <input type="text" class="config-value flex-1 px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-primary-500/20 focus:border-primary-500 bg-gray-50 focus:bg-white transition-all" placeholder="Value">
                    <button type="button" class="remove-config-btn px-2.5 py-2 bg-red-500 text-white rounded-lg hover:bg-red-400 transition-all hover:scale-105 flex-shrink-0">
                        <i class="fas fa-trash-alt"></i>
                    </button>
                </div>
            `;
            addConfigItemEventListeners();
            if (response.data.message) {
                showWarning('读取配置文件失败: ' + response.data.message);
            }
        }
    })
    .catch(error => {
        console.error('预览配置失败:', error);
        configItems.innerHTML = `
            <div class="config-item flex items-center gap-2">
                <input type="text" class="config-key flex-1 px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-primary-500/20 focus:border-primary-500 bg-gray-50 focus:bg-white transition-all" placeholder="Key">
                <span class="text-gray-400 font-semibold text-sm flex-shrink-0">=</span>
                <input type="text" class="config-value flex-1 px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-primary-500/20 focus:border-primary-500 bg-gray-50 focus:bg-white transition-all" placeholder="Value">
                <button type="button" class="remove-config-btn px-2.5 py-2 bg-red-500 text-white rounded-lg hover:bg-red-400 transition-all hover:scale-105 flex-shrink-0">
                    <i class="fas fa-trash-alt"></i>
                </button>
            </div>
        `;
        addConfigItemEventListeners();
        showWarning('预览配置失败，请检查文件格式');
    });
}

function renderConfigItems(configs) {
    const configItems = document.getElementById('configItems');
    configItems.innerHTML = '';
    
    if (configs && configs.length > 0) {
        configs.forEach(config => {
            const configItem = document.createElement('div');
            configItem.className = 'config-item flex items-center gap-2';
            configItem.innerHTML = `
                <input type="text" class="config-key flex-1 px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-primary-500/20 focus:border-primary-500 bg-gray-50 focus:bg-white transition-all" placeholder="Key" value="${escapeHtml(config.key)}">
                <span class="text-gray-400 font-semibold text-sm flex-shrink-0">=</span>
                <input type="text" class="config-value flex-1 px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-primary-500/20 focus:border-primary-500 bg-gray-50 focus:bg-white transition-all" placeholder="Value" value="${escapeHtml(config.value)}">
                <button type="button" class="remove-config-btn px-2.5 py-2 bg-red-500 text-white rounded-lg hover:bg-red-400 transition-all hover:scale-105 flex-shrink-0">
                    <i class="fas fa-trash-alt"></i>
                </button>
            `;
            configItems.appendChild(configItem);
        });
    } else {
        const configItem = document.createElement('div');
        configItem.className = 'config-item flex items-center gap-2';
        configItem.innerHTML = `
            <input type="text" class="config-key flex-1 px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-primary-500/20 focus:border-primary-500 bg-gray-50 focus:bg-white transition-all" placeholder="Key">
            <span class="text-gray-400 font-semibold text-sm flex-shrink-0">=</span>
            <input type="text" class="config-value flex-1 px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-primary-500/20 focus:border-primary-500 bg-gray-50 focus:bg-white transition-all" placeholder="Value">
            <button type="button" class="remove-config-btn px-2.5 py-2 bg-red-500 text-white rounded-lg hover:bg-red-400 transition-all hover:scale-105 flex-shrink-0">
                <i class="fas fa-trash-alt"></i>
            </button>
        `;
        configItems.appendChild(configItem);
    }
    
    addConfigItemEventListeners();
}

function escapeHtml(text) {
    if (!text) return '';
    const div = document.createElement('div');
    div.textContent = text;
    return div.innerHTML;
}

function closeUploadModal() {
    document.getElementById('uploadModal').classList.add('hidden');
    // 清空资源参数输入，避免下次打开残留上次的值
    const memoryEl = document.getElementById('uploadMemory');
    const timeoutEl = document.getElementById('uploadTimeout');
    const idleTimeEl = document.getElementById('uploadIdleTime');
    if (memoryEl) memoryEl.value = '';
    if (timeoutEl) timeoutEl.value = '';
    if (idleTimeEl) idleTimeEl.value = '';
}

function addConfigItemEventListeners() {
    document.getElementById('addConfigBtn').addEventListener('click', addConfigItem);
    
    document.querySelectorAll('.remove-config-btn').forEach(btn => {
        btn.addEventListener('click', function() {
            const configItem = this.closest('.config-item');
            if (configItem) {
                configItem.remove();
            }
        });
    });
}

function addConfigItem() {
    const configItems = document.getElementById('configItems');
    const newConfigItem = document.createElement('div');
    newConfigItem.className = 'config-item flex items-center gap-2';
    newConfigItem.innerHTML = `
        <input type="text" class="config-key flex-1 px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-primary-500/20 focus:border-primary-500 bg-gray-50 focus:bg-white transition-all" placeholder="Key">
        <span class="text-gray-400 font-semibold text-sm flex-shrink-0">=</span>
        <input type="text" class="config-value flex-1 px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-primary-500/20 focus:border-primary-500 bg-gray-50 focus:bg-white transition-all" placeholder="Value">
        <button type="button" class="remove-config-btn px-2.5 py-2 bg-red-500 text-white rounded-lg hover:bg-red-400 transition-all hover:scale-105 flex-shrink-0">
            <i class="fas fa-trash-alt"></i>
        </button>
    `;
    configItems.appendChild(newConfigItem);
    
    newConfigItem.querySelector('.remove-config-btn').addEventListener('click', function() {
        newConfigItem.remove();
    });
}

function uploadMcpPackage() {
    const fileInput = document.getElementById('mcpFile');
    const file = fileInput.files[0];
    
    if (!file) {
        showWarning('请选择MCP Zip包');
        return;
    }

    // 收集并校验资源参数（内存 / 超时时间 / 空闲时间）
    // 仅当用户实际填写时才发送，留空表示沿用上一次配置（升级）或平台默认值（首次上传）
    const memoryInput = document.getElementById('uploadMemory');
    const timeoutInput = document.getElementById('uploadTimeout');
    const idleTimeInput = document.getElementById('uploadIdleTime');

    const memoryStr = memoryInput ? memoryInput.value.trim() : '';
    const timeoutStr = timeoutInput ? timeoutInput.value.trim() : '';
    const idleTimeStr = idleTimeInput ? idleTimeInput.value.trim() : '';

    const intRegex = /^\d+$/;

    let memory = null;
    let timeout = null;
    let idleTime = null;

    if (memoryStr !== '') {
        if (!intRegex.test(memoryStr)) {
            showWarning('内存必须是整数');
            return;
        }
        memory = parseInt(memoryStr);
        if (memory < 0 || memory > 8192) {
            showWarning('内存必须是0-8192之间的整数');
            return;
        }
    }

    if (timeoutStr !== '') {
        if (!intRegex.test(timeoutStr)) {
            showWarning('超时时间必须是整数');
            return;
        }
        timeout = parseInt(timeoutStr);
        if (timeout < 0 || timeout > maxTimeout) {
            showWarning(`超时时间必须是0-${maxTimeout}之间的整数`);
            return;
        }
    }

    if (idleTimeStr !== '') {
        if (!intRegex.test(idleTimeStr)) {
            showWarning('空闲时间必须是整数');
            return;
        }
        idleTime = parseInt(idleTimeStr);
        if (idleTime < 0 || idleTime > maxTimeout) {
            showWarning(`空闲时间必须是0-${maxTimeout}之间的整数`);
            return;
        }
    }

    const configItems = document.querySelectorAll('#configItems .config-item');
    const configMap = {};

    for (const item of configItems) {
        const key = item.querySelector('.config-key').value.trim();
        const value = item.querySelector('.config-value').value.trim();

        if (key) {
            configMap[key] = value;
        }
    }

    const formData = new FormData();
    formData.append('file', file);
    if (Object.keys(configMap).length > 0) {
        formData.append('config', JSON.stringify(configMap));
    }
    if (memory !== null) {
        formData.append('memory', memory);
    }
    if (timeout !== null) {
        formData.append('timeout', timeout);
    }
    if (idleTime !== null) {
        formData.append('idleTime', idleTime);
    }
    
    Swal.fire({
        title: '上传中...',
        html: '正在上传文件，请稍候...',
        allowOutsideClick: false,
        didOpen: () => {
            Swal.showLoading();
        }
    });
    
    axios.post('/mcp/deploy/commit', formData, {
        headers: {
            'Content-Type': 'multipart/form-data'
        },
        onUploadProgress: function(progressEvent) {
            const percentCompleted = Math.round((progressEvent.loaded * 100) / progressEvent.total);
        }
    })
    .then(response => {
        Swal.close();
        if (response.data.code === 0) {
            const deployId = response.data.data;
            showSuccess('上传成功，开始部署');
            closeUploadModal();
            openDeployLogModal(deployId);
        } else {
            showError('上传失败: ' + response.data.message);
        }
    })
    .catch(error => {
        Swal.close();
        console.error('上传MCP包失败:', error);
        showError('上传MCP包失败');
    });
}

function openDeployLogModal(deployId) {
    currentDeployId = deployId;
    document.getElementById('deployLogModal').classList.remove('hidden');
    const logContent = document.getElementById('deployLogContent');
    logContent.innerHTML = '<div class="text-center text-gray-400 py-5">正在获取部署日志...</div>';
    
    connectToLogStream(deployId);
}

function closeDeployLogModal() {
    document.getElementById('deployLogModal').classList.add('hidden');
    currentDeployId = null;
    if (logEventSource) {
        logEventSource.close();
        logEventSource = null;
    }
    
    if (isFullscreen) {
        const dialog = document.getElementById('deployLogDialog');
        const btn = document.getElementById('fullscreenBtn');
        const icon = btn.querySelector('i');
        dialog.classList.add('w-[95%]', 'max-w-6xl', 'h-[85vh]');
        dialog.classList.remove('w-full', 'h-full', 'max-w-none', 'rounded-none');
        icon.classList.remove('fa-compress');
        icon.classList.add('fa-expand');
        isFullscreen = false;
    }
    
    loadFnList();
}

let logEventSource = null;
let isFullscreen = false;

function toggleDeployLogFullscreen() {
    const dialog = document.getElementById('deployLogDialog');
    const btn = document.getElementById('fullscreenBtn');
    const icon = btn.querySelector('i');
    
    if (!isFullscreen) {
        dialog.classList.remove('w-[95%]', 'max-w-6xl', 'h-[85vh]');
        dialog.classList.add('w-full', 'h-full', 'max-w-none', 'rounded-none');
        icon.classList.remove('fa-expand');
        icon.classList.add('fa-compress');
        isFullscreen = true;
    } else {
        dialog.classList.add('w-[95%]', 'max-w-6xl', 'h-[85vh]');
        dialog.classList.remove('w-full', 'h-full', 'max-w-none', 'rounded-none');
        icon.classList.remove('fa-compress');
        icon.classList.add('fa-expand');
        isFullscreen = false;
    }
}

function connectToLogStream(deployId) {
    const logContent = document.getElementById('deployLogContent');
    
    logEventSource = new EventSource(`/mcp/deploy/logs/stream?deployId=${deployId}`);
    
    logEventSource.onmessage = function(event) {
        if (logContent.innerHTML === '<div class="text-center text-gray-400 py-5">正在获取部署日志...</div>') {
            logContent.innerHTML = '';
        }
        const logEntry = document.createElement('div');
        logEntry.textContent = event.data;
        logContent.appendChild(logEntry);
        logContent.scrollTop = logContent.scrollHeight;
    };
    
    logEventSource.onerror = function(error) {
        console.error('日志流连接错误:', error);
        const errorEntry = document.createElement('div');
        errorEntry.textContent = '日志流连接断开';
        errorEntry.className = 'text-yellow-600';
        logContent.appendChild(errorEntry);
        logEventSource.close();
        logEventSource = null;
    };
    
    logEventSource.onopen = function() {
        console.log('日志流连接已建立');
    };
}

function downloadDeployLog() {
    if (!currentDeployId) {
        showWarning('无法获取部署ID');
        return;
    }
    window.location.href = `/mcp/deploy/logs/download?deployId=${currentDeployId}`;
}

function openSyslogModal(fnId) {
    currentSyslogFnId = fnId;
    document.getElementById('syslogModal').classList.remove('hidden');
    const logContent = document.getElementById('syslogContent');
    logContent.innerHTML = '<div class="text-center text-gray-400 py-5">正在获取运行日志...</div>';
    
    refreshSyslog();
}

function refreshSyslog() {
    if (!currentSyslogFnId) return;
    
    const logContent = document.getElementById('syslogContent');
    const refreshBtnIcon = document.getElementById('syslogRefreshBtn') ? document.getElementById('syslogRefreshBtn').querySelector('i') : null;
    
    if (refreshBtnIcon) {
        refreshBtnIcon.classList.add('fa-spin');
    }
    
    axios.get(`/mcp/syslog/last?fnId=${currentSyslogFnId}&count=1000`)
        .then(response => {
            if (refreshBtnIcon) refreshBtnIcon.classList.remove('fa-spin');
            
            if (response.data.code === 0) {
                const logs = response.data.data;
                if (logs && logs.length > 0) {
                    logContent.innerHTML = logs.join('\n');
                    logContent.scrollTop = logContent.scrollHeight;
                } else {
                    logContent.innerHTML = '<div class="text-center text-gray-400 py-5">暂无日志</div>';
                }
            } else {
                logContent.innerHTML = `<div class="text-center text-red-500 py-5">获取日志失败: ${response.data.message}</div>`;
            }
        })
        .catch(error => {
            if (refreshBtnIcon) refreshBtnIcon.classList.remove('fa-spin');
            console.error('获取运行日志失败:', error);
            logContent.innerHTML = '<div class="text-center text-red-500 py-5">获取日志失败</div>';
        });
}

function closeSyslogModal() {
    document.getElementById('syslogModal').classList.add('hidden');
    currentSyslogFnId = null;
    
    if (isSyslogFullscreen) {
        const dialog = document.getElementById('syslogDialog');
        const btn = document.getElementById('syslogFullscreenBtn');
        const icon = btn.querySelector('i');
        dialog.classList.add('w-[95%]', 'max-w-6xl', 'h-[85vh]');
        dialog.classList.remove('w-full', 'h-full', 'max-w-none', 'rounded-none');
        icon.classList.remove('fa-compress');
        icon.classList.add('fa-expand');
        isSyslogFullscreen = false;
    }
}

function toggleSyslogFullscreen() {
    const dialog = document.getElementById('syslogDialog');
    const btn = document.getElementById('syslogFullscreenBtn');
    const icon = btn.querySelector('i');
    
    if (!isSyslogFullscreen) {
        dialog.classList.remove('w-[95%]', 'max-w-6xl', 'h-[85vh]');
        dialog.classList.add('w-full', 'h-full', 'max-w-none', 'rounded-none');
        icon.classList.remove('fa-expand');
        icon.classList.add('fa-compress');
        isSyslogFullscreen = true;
    } else {
        dialog.classList.add('w-[95%]', 'max-w-6xl', 'h-[85vh]');
        dialog.classList.remove('w-full', 'h-full', 'max-w-none', 'rounded-none');
        icon.classList.remove('fa-compress');
        icon.classList.add('fa-expand');
        isSyslogFullscreen = false;
    }
}

function downloadSyslog() {
    if (!currentSyslogFnId) {
        showWarning('无法获取应用ID');
        return;
    }
    window.location.href = `/mcp/syslog/download?fnId=${currentSyslogFnId}`;
}
