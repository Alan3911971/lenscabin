/**
 * LensCabin 前端监控系统
 * 功能：全局错误监听、网络请求监控、页面性能监控、用户行为监控
 */

(function() {
    'use strict';

    // 监控配置
    var config = {
        // 后端错误日志上报API
        reportUrl: '/api/monitor/report',
        // 是否开启控制台输出
        debug: true,
        // 采样率（0-1）
        sampleRate: 1.0,
        // 最大错误堆栈长度
        maxStackLength: 2000
    };

    // 监控数据收集器
    var Monitor = {
        // 页面信息
        pageInfo: {
            url: window.location.href,
            title: document.title,
            referrer: document.referrer,
            userAgent: navigator.userAgent,
            language: navigator.language,
            platform: navigator.platform,
            screenWidth: window.screen.width,
            screenHeight: window.screen.height,
            windowWidth: window.innerWidth,
            windowHeight: window.innerHeight,
            colorDepth: window.screen.colorDepth,
            pixelRatio: window.devicePixelRatio || 1
        },

        // 用户信息
        userInfo: {
            sessionId: getSessionId(),
            userId: getUserId(),
            visitTime: new Date().toISOString()
        },

        // 错误队列
        errorQueue: [],

        // 性能数据
        performanceData: null,

        // 初始化
        init: function() {
            this.initErrorListener();
            this.initNetworkMonitor();
            this.initPerformanceMonitor();
            this.initUserBehaviorMonitor();
            this.initPageVisibilityMonitor();
            this.log('前端监控系统已初始化');
        },

        // 初始化错误监听
        initErrorListener: function() {
            var self = this;

            // JavaScript错误监听
            window.onerror = function(message, source, lineno, colno, error) {
                self.reportError({
                    type: 'javascript_error',
                    message: message,
                    source: source,
                    lineno: lineno,
                    colno: colno,
                    stack: error ? error.stack : null,
                    timestamp: new Date().toISOString()
                });
                return false;
            };

            // Promise未捕获异常监听
            window.addEventListener('unhandledrejection', function(event) {
                self.reportError({
                    type: 'promise_rejection',
                    message: event.reason ? (event.reason.message || String(event.reason)) : 'Unknown promise rejection',
                    stack: event.reason ? event.reason.stack : null,
                    timestamp: new Date().toISOString()
                });
            });

            // 资源加载错误监听
            window.addEventListener('error', function(event) {
                if (event.target && (event.target.src || event.target.href)) {
                    self.reportError({
                        type: 'resource_error',
                        message: 'Resource load failed: ' + (event.target.src || event.target.href),
                        tagName: event.target.tagName,
                        src: event.target.src,
                        href: event.target.href,
                        timestamp: new Date().toISOString()
                    });
                }
            }, true);

            // Vue错误监听（如果有Vue）
            if (window.Vue && Vue.config) {
                Vue.config.errorHandler = function(err, vm, info) {
                    self.reportError({
                        type: 'vue_error',
                        message: err.message,
                        stack: err.stack,
                        component: vm ? vm.$options.name : null,
                        info: info,
                        timestamp: new Date().toISOString()
                    });
                };
            }

            // React错误监听（如果有React）
            if (window.React) {
                // React错误边界需要在组件中处理
            }
        },

        // 初始化网络请求监控
        initNetworkMonitor: function() {
            var self = this;

            // XMLHttpRequest监控
            var originalXHROpen = XMLHttpRequest.prototype.open;
            var originalXHRSend = XMLHttpRequest.prototype.send;

            XMLHttpRequest.prototype.open = function(method, url) {
                this._monitorData = {
                    method: method,
                    url: url,
                    startTime: new Date().getTime()
                };
                return originalXHROpen.apply(this, arguments);
            };

            XMLHttpRequest.prototype.send = function() {
                var selfXHR = this;
                var originalOnReadyStateChange = this.onreadystatechange;

                this.onreadystatechange = function() {
                    if (selfXHR.readyState === 4) {
                        var duration = new Date().getTime() - selfXHR._monitorData.startTime;
                        var status = selfXHR.status;

                        // 记录网络请求
                        self.reportNetworkRequest({
                            method: selfXHR._monitorData.method,
                            url: selfXHR._monitorData.url,
                            status: status,
                            duration: duration,
                            responseType: selfXHR.responseType,
                            timestamp: new Date().toISOString()
                        });

                        // 网络错误
                        if (status === 0 || status >= 500) {
                            self.reportError({
                                type: 'network_error',
                                message: 'Network request failed: ' + selfXHR._monitorData.method + ' ' + selfXHR._monitorData.url,
                                status: status,
                                duration: duration,
                                timestamp: new Date().toISOString()
                            });
                        }
                    }

                    if (originalOnReadyStateChange) {
                        return originalOnReadyStateChange.apply(this, arguments);
                    }
                };

                return originalXHRSend.apply(this, arguments);
            };

            // Fetch监控
            if (window.fetch) {
                var originalFetch = window.fetch;
                window.fetch = function(url, options) {
                    var startTime = new Date().getTime();
                    var method = (options && options.method) || 'GET';

                    return originalFetch.apply(this, arguments).then(function(response) {
                        var duration = new Date().getTime() - startTime;
                        var status = response.status;

                        // 记录网络请求
                        self.reportNetworkRequest({
                            method: method,
                            url: typeof url === 'string' ? url : url.url,
                            status: status,
                            duration: duration,
                            timestamp: new Date().toISOString()
                        });

                        // 网络错误
                        if (status >= 500) {
                            self.reportError({
                                type: 'network_error',
                                message: 'Fetch request failed: ' + method + ' ' + (typeof url === 'string' ? url : url.url),
                                status: status,
                                duration: duration,
                                timestamp: new Date().toISOString()
                            });
                        }

                        return response;
                    }).catch(function(error) {
                        var duration = new Date().getTime() - startTime;

                        self.reportError({
                            type: 'network_error',
                            message: 'Fetch request error: ' + (error.message || String(error)),
                            method: method,
                            url: typeof url === 'string' ? url : url.url,
                            duration: duration,
                            stack: error.stack,
                            timestamp: new Date().toISOString()
                        });

                        throw error;
                    });
                };
            }
        },

        // 初始化性能监控
        initPerformanceMonitor: function() {
            var self = this;

            // 页面加载完成后收集性能数据
            window.addEventListener('load', function() {
                setTimeout(function() {
                    self.collectPerformanceData();
                }, 0);
            });

            // 页面卸载前上报性能数据
            window.addEventListener('beforeunload', function() {
                self.reportPerformanceData();
            });
        },

        // 收集性能数据
        collectPerformanceData: function() {
            if (!window.performance || !window.performance.timing) {
                return;
            }

            var timing = window.performance.timing;
            var navigation = window.performance.getEntriesByType('navigation')[0];

            this.performanceData = {
                // 网络时间
                dnsLookupTime: timing.domainLookupEnd - timing.domainLookupStart,
                tcpConnectTime: timing.connectEnd - timing.connectStart,
                sslTime: timing.secureConnectionStart ? timing.connectEnd - timing.secureConnectionStart : 0,
                ttfbTime: timing.responseStart - timing.requestStart,
                downloadTime: timing.responseEnd - timing.responseStart,

                // 解析渲染时间
                domParseTime: timing.domInteractive - timing.responseEnd,
                domContentLoadedTime: timing.domContentLoadedEventEnd - timing.domContentLoadedEventStart,
                domCompleteTime: timing.domComplete - timing.domInteractive,
                loadEventTime: timing.loadEventEnd - timing.loadEventStart,

                // 总时间
                firstPaintTime: this.getFirstPaintTime(),
                firstContentfulPaintTime: this.getFirstContentfulPaintTime(),
                domContentLoaded: timing.domContentLoadedEventEnd - timing.navigationStart,
                pageLoadTime: timing.loadEventEnd - timing.navigationStart,

                // 资源数量
                resourceCount: window.performance.getEntriesByType('resource').length,

                timestamp: new Date().toISOString()
            };

            this.log('性能数据已收集', this.performanceData);
        },

        // 获取首次绘制时间
        getFirstPaintTime: function() {
            if (window.performance && window.performance.getEntriesByName) {
                var firstPaint = window.performance.getEntriesByName('first-paint')[0];
                if (firstPaint) {
                    return firstPaint.startTime;
                }
            }
            return null;
        },

        // 获取首次内容绘制时间
        getFirstContentfulPaintTime: function() {
            if (window.performance && window.performance.getEntriesByName) {
                var firstContentfulPaint = window.performance.getEntriesByName('first-contentful-paint')[0];
                if (firstContentfulPaint) {
                    return firstContentfulPaint.startTime;
                }
            }
            return null;
        },

        // 上报性能数据
        reportPerformanceData: function() {
            if (!this.performanceData) {
                return;
            }

            this.sendData({
                type: 'performance',
                pageInfo: this.pageInfo,
                userInfo: this.userInfo,
                data: this.performanceData
            });
        },

        // 初始化用户行为监控
        initUserBehaviorMonitor: function() {
            var self = this;
            var behaviorQueue = [];
            var lastReportTime = new Date().getTime();

            // 点击事件
            document.addEventListener('click', function(event) {
                var target = event.target;
                var behavior = {
                    type: 'click',
                    tagName: target.tagName,
                    id: target.id,
                    className: target.className,
                    text: target.innerText ? target.innerText.substring(0, 100) : null,
                    x: event.clientX,
                    y: event.clientY,
                    timestamp: new Date().toISOString()
                };
                behaviorQueue.push(behavior);
                self.checkBehaviorReport(behaviorQueue, lastReportTime);
            }, true);

            // 滚动事件（节流）
            var scrollTimeout = null;
            window.addEventListener('scroll', function() {
                if (scrollTimeout) {
                    return;
                }
                scrollTimeout = setTimeout(function() {
                    behaviorQueue.push({
                        type: 'scroll',
                        scrollTop: window.pageYOffset,
                        scrollHeight: document.documentElement.scrollHeight,
                        timestamp: new Date().toISOString()
                    });
                    scrollTimeout = null;
                }, 500);
            }, true);

            // 输入事件（节流）
            var inputTimeout = null;
            document.addEventListener('input', function(event) {
                if (inputTimeout) {
                    return;
                }
                inputTimeout = setTimeout(function() {
                    var target = event.target;
                    behaviorQueue.push({
                        type: 'input',
                        tagName: target.tagName,
                        id: target.id,
                        name: target.name,
                        inputLength: target.value ? target.value.length : 0,
                        timestamp: new Date().toISOString()
                    });
                    inputTimeout = null;
                }, 1000);
            }, true);

            // 页面停留时间
            setInterval(function() {
                var stayTime = (new Date().getTime() - new Date(self.userInfo.visitTime).getTime()) / 1000;
                self.log('页面停留时间: ' + stayTime + '秒');
            }, 60000);
        },

        // 检查是否需要上报行为数据
        checkBehaviorReport: function(queue, lastReportTime) {
            var currentTime = new Date().getTime();
            if (queue.length >= 10 || (currentTime - lastReportTime) > 30000) {
                this.sendData({
                    type: 'user_behavior',
                    pageInfo: this.pageInfo,
                    userInfo: this.userInfo,
                    data: queue.splice(0, queue.length)
                });
                lastReportTime = currentTime;
            }
        },

        // 初始化页面可见性监控
        initPageVisibilityMonitor: function() {
            var self = this;
            var hiddenTime = null;

            document.addEventListener('visibilitychange', function() {
                if (document.hidden) {
                    hiddenTime = new Date().getTime();
                    self.log('页面隐藏');
                } else {
                    if (hiddenTime) {
                        var hiddenDuration = (new Date().getTime() - hiddenTime) / 1000;
                        self.log('页面显示，隐藏时长: ' + hiddenDuration + '秒');
                        hiddenTime = null;
                    }
                }
            });
        },

        // 上报错误
        reportError: function(errorData) {
            // 采样
            if (Math.random() > config.sampleRate) {
                return;
            }

            // 截断错误堆栈
            if (errorData.stack && errorData.stack.length > config.maxStackLength) {
                errorData.stack = errorData.stack.substring(0, config.maxStackLength) + '...';
            }

            this.errorQueue.push(errorData);
            this.log('错误已记录', errorData);

            // 立即上报严重错误
            if (errorData.type === 'javascript_error' || errorData.type === 'network_error') {
                this.flushErrorQueue();
            }
        },

        // 上报网络请求
        reportNetworkRequest: function(requestData) {
            // 只记录慢请求和错误请求
            if (requestData.status < 400 && requestData.duration < 3000) {
                return;
            }

            this.sendData({
                type: 'network_request',
                pageInfo: this.pageInfo,
                userInfo: this.userInfo,
                data: requestData
            });
        },

        // 刷新错误队列
        flushErrorQueue: function() {
            if (this.errorQueue.length === 0) {
                return;
            }

            var errors = this.errorQueue.splice(0, this.errorQueue.length);
            this.sendData({
                type: 'error',
                pageInfo: this.pageInfo,
                userInfo: this.userInfo,
                data: errors
            });
        },

        // 发送数据到后端
        sendData: function(data) {
            try {
                // 使用navigator.sendBeacon（如果支持）
                if (navigator.sendBeacon) {
                    var blob = new Blob([JSON.stringify(data)], {type: 'application/json'});
                    navigator.sendBeacon(config.reportUrl, blob);
                    return;
                }

                // 降级使用XMLHttpRequest
                var xhr = new XMLHttpRequest();
                xhr.open('POST', config.reportUrl, true);
                xhr.setRequestHeader('Content-Type', 'application/json');
                xhr.send(JSON.stringify(data));
            } catch (e) {
                this.log('数据上报失败', e);
            }
        },

        // 日志输出
        log: function(message, data) {
            if (config.debug && window.console) {
                console.log('[Monitor] ' + message, data || '');
            }
        }
    };

    // 获取会话ID
    function getSessionId() {
        var sessionId = sessionStorage.getItem('monitor_session_id');
        if (!sessionId) {
            sessionId = 'sess_' + Date.now() + '_' + Math.random().toString(36).substr(2, 9);
            sessionStorage.setItem('monitor_session_id', sessionId);
        }
        return sessionId;
    }

    // 获取用户ID
    function getUserId() {
        // 尝试从cookie或localStorage获取用户ID
        var userId = localStorage.getItem('user_id') || getCookie('user_id');
        if (!userId) {
            userId = 'guest_' + Date.now() + '_' + Math.random().toString(36).substr(2, 9);
            localStorage.setItem('user_id', userId);
        }
        return userId;
    }

    // 获取cookie
    function getCookie(name) {
        var match = document.cookie.match(new RegExp('(^| )' + name + '=([^;]+)'));
        return match ? match[2] : null;
    }

    // 页面加载完成后初始化
    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', function() {
            Monitor.init();
        });
    } else {
        Monitor.init();
    }

    // 暴露到全局
    window.LensCabinMonitor = Monitor;

})();
