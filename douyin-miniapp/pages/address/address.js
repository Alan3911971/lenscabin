// pages/address/address.js
var app = getApp();

Page({
  data: {
    addresses: [],
    showModal: false,
    editingId: null,
    form: {
      name: '',
      phone: '',
      address: '',
      isDefault: false
    },
    loggedIn: false
  },

  onLoad() {
    this.loadAddresses();
  },

  onShow() {
    var userId = tt.getStorageSync('userId');
    this.setData({ loggedIn: !!userId });
    this.loadAddresses();
  },

  // 当前登录 userId（未登录为 null）
  getUserId() {
    return tt.getStorageSync('userId') || null;
  },

  // 加载地址列表（已登录：后端+本地合并；未登录：本地）
  loadAddresses() {
    var that = this;
    var localAddresses = tt.getStorageSync('addresses') || [];
    // 兼容旧的单地址缓存
    if (localAddresses.length === 0) {
      var singleAddress = tt.getStorageSync('address');
      if (singleAddress && singleAddress.name) {
        localAddresses = [{
          id: Date.now(),
          serverId: null,
          name: singleAddress.name,
          phone: singleAddress.phone,
          address: singleAddress.address,
          isDefault: true
        }];
        tt.setStorageSync('addresses', localAddresses);
      }
    }

    var userId = this.getUserId();
    if (!userId) {
      this.setData({ addresses: localAddresses });
      console.log('未登录，使用本地地址，共' + localAddresses.length + '个');
      return;
    }

    // 已登录：拉取后端地址列表
    tt.request({
      url: app.globalData.apiBase + '/addresses?userId=' + userId,
      method: 'GET',
      success: function(res) {
        console.log('后端地址列表:', JSON.stringify(res.data));
        var serverList = (res.data && res.data.addresses) ? res.data.addresses : [];
        var merged = serverList.map(function(a) {
          return {
            id: a.id,
            serverId: a.id,
            name: a.consignee,
            phone: a.phone,
            address: a.address,
            isDefault: !!a.isDefault
          };
        });
        // 本地有、后端没有的地址 -> 合并展示并自动上传
        var localOnly = localAddresses.filter(function(l) {
          return !merged.some(function(s) {
            return s.phone === l.phone && s.address === l.address;
          });
        });
        merged = merged.concat(localOnly);
        that.setData({ addresses: merged });
        if (localOnly.length > 0) {
          that.syncLocalToServer(localOnly);
        }
      },
      fail: function(err) {
        console.log('后端地址加载失败，使用本地:', err);
        that.setData({ addresses: localAddresses });
      }
    });
  },

  // 把本地地址同步上传到账号
  syncLocalToServer(list) {
    var that = this;
    if (!list || list.length === 0) return;
    list.forEach(function(item) {
      that.saveToServer(item);
    });
  },

  // 同步单条到后端（成功后把本地 id 更新为后端 id）
  saveToServer(item) {
    var that = this;
    var userId = this.getUserId();
    if (!userId) return;
    tt.request({
      url: app.globalData.apiBase + '/addresses/save',
      method: 'POST',
      data: {
        siteId: 1,
        userId: userId,
        id: item.serverId,
        consignee: item.name,
        phone: item.phone,
        address: item.address,
        region: '',
        isDefault: !!item.isDefault
      },
      success: function(res) {
        console.log('地址同步后端成功:', JSON.stringify(res.data));
        if (res.data && res.data.addressId) {
          var addresses = tt.getStorageSync('addresses') || [];
          addresses = addresses.map(function(a) {
            if (a.id === item.id) {
              a.serverId = res.data.addressId;
            }
            return a;
          });
          tt.setStorageSync('addresses', addresses);
        }
      },
      fail: function(err) {
        console.log('地址同步后端失败:', err);
      }
    });
  },

  // 选择地址
  selectAddress(e) {
    var id = e.currentTarget.dataset.id;
    var pages = getCurrentPages();
    if (pages.length > 1) {
      var prevPage = pages[pages.length - 2];
      var address = this.data.addresses.find(function(a) { return a.id == id; });
      if (address && prevPage.setData) {
        prevPage.setData({
          name: address.name,
          phone: address.phone,
          address: address.address
        });
        tt.setStorageSync('address', {
          name: address.name,
          phone: address.phone,
          address: address.address
        });
      }
      tt.navigateBack();
    }
  },

  // 新增地址
  addAddress() {
    this.setData({
      showModal: true,
      editingId: null,
      form: {
        name: '',
        phone: '',
        address: '',
        isDefault: false
      }
    });
  },

  // 编辑地址
  editAddress(e) {
    var id = e.currentTarget.dataset.id;
    var address = this.data.addresses.find(function(a) { return a.id == id; });
    if (address) {
      this.setData({
        showModal: true,
        editingId: id,
        form: {
          name: address.name,
          phone: address.phone,
          address: address.address,
          isDefault: address.isDefault
        }
      });
    }
  },

  // 删除地址
  deleteAddress(e) {
    var id = e.currentTarget.dataset.id;
    var that = this;
    var address = this.data.addresses.find(function(a) { return a.id == id; });
    tt.showModal({
      title: '确认删除',
      content: '确定要删除这个地址吗？',
      confirmColor: '#e74c3c',
      success: function(res) {
        if (res.confirm) {
          // 已登录且该地址有后端记录 -> 同步删除后端
          var userId = that.getUserId();
          if (userId && address && address.serverId) {
            tt.request({
              url: app.globalData.apiBase + '/addresses/delete',
              method: 'POST',
              data: { addressId: address.serverId },
              fail: function() { console.log('后端删除失败'); }
            });
          }
          var addresses = that.data.addresses.filter(function(a) { return a.id != id; });
          tt.setStorageSync('addresses', addresses);
          that.setData({ addresses: addresses });
          tt.showToast({ title: '删除成功', icon: 'success' });
        }
      }
    });
  },

  // 关闭弹窗
  closeModal() {
    this.setData({ showModal: false });
  },

  // 空事件（阻止弹窗内容点击冒泡到遮罩）
  noop() {},

  // 输入框输入
  onInput(e) {
    var field = e.currentTarget.dataset.field;
    var value = e.detail.value;
    var form = this.data.form;
    form[field] = value;
    this.setData({ form: form });
  },

  // 开关切换
  onSwitchChange(e) {
    var form = this.data.form;
    form.isDefault = e.detail.value;
    this.setData({ form: form });
  },

  // 保存地址
  saveAddress() {
    var that = this;
    var form = this.data.form;
    if (!form.name) {
      tt.showToast({ title: '请输入收货人姓名', icon: 'none' });
      return;
    }
    if (!form.phone || !/^1[3-9]\d{9}$/.test(form.phone)) {
      tt.showToast({ title: '请输入正确的手机号', icon: 'none' });
      return;
    }
    if (!form.address) {
      tt.showToast({ title: '请输入详细地址', icon: 'none' });
      return;
    }

    var addresses = this.data.addresses;
    var editingId = this.data.editingId;
    var savedItem = null;

    if (editingId) {
      // 编辑地址
      addresses = addresses.map(function(a) {
        if (a.id == editingId) {
          savedItem = {
            id: a.id,
            serverId: a.serverId,
            name: form.name,
            phone: form.phone,
            address: form.address,
            isDefault: form.isDefault
          };
          return savedItem;
        }
        if (form.isDefault) {
          a.isDefault = false;
        }
        return a;
      });
    } else {
      // 新增地址（本地 id 用时间戳，避免与后端 id 冲突）
      var newId = Date.now();
      if (form.isDefault) {
        addresses = addresses.map(function(a) {
          a.isDefault = false;
          return a;
        });
      }
      savedItem = {
        id: newId,
        serverId: null,
        name: form.name,
        phone: form.phone,
        address: form.address,
        isDefault: form.isDefault
      };
      addresses.push(savedItem);
    }

    tt.setStorageSync('addresses', addresses);

    // 更新单个地址（用于下单页面）
    var defaultAddress = addresses.find(function(a) { return a.isDefault; }) || addresses[0];
    if (defaultAddress) {
      tt.setStorageSync('address', {
        name: defaultAddress.name,
        phone: defaultAddress.phone,
        address: defaultAddress.address
      });
    }

    this.setData({ addresses: addresses, showModal: false });

    // 已登录：同步到账号
    var userId = this.getUserId();
    if (userId) {
      this.saveToServer(savedItem);
      tt.showToast({ title: '已保存并同步到账号', icon: 'success' });
    } else {
      tt.showToast({ title: '已保存，登录后自动同步到账号', icon: 'none' });
    }
  }
});
