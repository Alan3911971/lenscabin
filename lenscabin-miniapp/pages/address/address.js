// pages/address/address.js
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
    }
  },

  onLoad() {
    this.loadAddresses();
  },

  onShow() {
    this.loadAddresses();
  },

  // 加载地址列表
  loadAddresses() {
    var addresses = wx.getStorageSync('addresses') || [];
    // 如果没有地址列表，但有单个地址，转换为列表
    if (addresses.length === 0) {
      var singleAddress = wx.getStorageSync('address');
      if (singleAddress && singleAddress.name) {
        addresses = [{
          id: 1,
          name: singleAddress.name,
          phone: singleAddress.phone,
          address: singleAddress.address,
          isDefault: true
        }];
        wx.setStorageSync('addresses', addresses);
      }
    }
    this.setData({ addresses: addresses });
    console.log('加载地址列表，共' + addresses.length + '个地址');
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
        wx.setStorageSync('address', {
          name: address.name,
          phone: address.phone,
          address: address.address
        });
      }
      wx.navigateBack();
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
    wx.showModal({
      title: '确认删除',
      content: '确定要删除这个地址吗？',
      confirmColor: '#e74c3c',
      success: function(res) {
        if (res.confirm) {
          var addresses = that.data.addresses.filter(function(a) { return a.id != id; });
          wx.setStorageSync('addresses', addresses);
          that.setData({ addresses: addresses });
          wx.showToast({ title: '删除成功', icon: 'success' });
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
      wx.showToast({ title: '请输入收货人姓名', icon: 'none' });
      return;
    }
    if (!form.phone || !/^1[3-9]\d{9}$/.test(form.phone)) {
      wx.showToast({ title: '请输入正确的手机号', icon: 'none' });
      return;
    }
    if (!form.address) {
      wx.showToast({ title: '请输入详细地址', icon: 'none' });
      return;
    }

    var addresses = this.data.addresses;
    
    if (this.data.editingId) {
      // 编辑地址
      addresses = addresses.map(function(a) {
        if (a.id == that.data.editingId) {
          return {
            id: a.id,
            name: form.name,
            phone: form.phone,
            address: form.address,
            isDefault: form.isDefault
          };
        }
        if (form.isDefault) {
          a.isDefault = false;
        }
        return a;
      });
    } else {
      // 新增地址
      var newId = addresses.length > 0 ? Math.max.apply(null, addresses.map(function(a) { return a.id; })) + 1 : 1;
      if (form.isDefault) {
        addresses = addresses.map(function(a) {
          a.isDefault = false;
          return a;
        });
      }
      addresses.push({
        id: newId,
        name: form.name,
        phone: form.phone,
        address: form.address,
        isDefault: form.isDefault
      });
    }

    wx.setStorageSync('addresses', addresses);
    
    // 更新单个地址（用于下单页面）
    var defaultAddress = addresses.find(function(a) { return a.isDefault; }) || addresses[0];
    if (defaultAddress) {
      wx.setStorageSync('address', {
        name: defaultAddress.name,
        phone: defaultAddress.phone,
        address: defaultAddress.address
      });
    }

    this.setData({ addresses: addresses, showModal: false });
    wx.showToast({ title: '保存成功', icon: 'success' });
  }
});
