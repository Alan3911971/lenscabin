
from PIL import Image, ImageDraw, ImageFont
import os

# 确保目录存在
os.makedirs(r'D:\workspace-java\lenscabin-platform\lenscabin-miniapp\images', exist_ok=True)

def create_tryon_icon(color, filename):
    """创建AI试戴图标 - 融合眼镜和AI科技元素"""
    # 创建81x81透明背景图片
    img = Image.new('RGBA', (81, 81), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)
    
    # 绘制智能眼镜轮廓
    # 左镜框（圆角矩形更像智能眼镜）
    draw.rounded_rectangle([6, 24, 38, 54], radius=8, outline=color, width=3)
    # 右镜框
    draw.rounded_rectangle([43, 24, 75, 54], radius=8, outline=color, width=3)
    # 鼻梁连接
    draw.line([38, 38, 43, 38], fill=color, width=3)
    # 左镜腿
    draw.line([6, 30, 0, 25], fill=color, width=3)
    # 右镜腿
    draw.line([75, 30, 81, 25], fill=color, width=3)
    
    # 绘制AI科技元素 - 左镜片中的扫描线
    for i in range(3):
        y = 32 + i * 6
        draw.line([12, y, 32, y], fill=color, width=1)
    
    # 右镜片中的AI标识
    try:
        font = ImageFont.truetype('arial.ttf', 11)
    except:
        font = ImageFont.load_default()
    draw.text((48, 32), 'AI', fill=color, font=font)
    
    # 绘制科技感光点
    draw.ellipse([14, 44, 18, 48], fill=color)
    draw.ellipse([26, 44, 30, 48], fill=color)
    
    img.save(filename)
    print(f'图标已保存: {filename}')

def create_home_icon(color, filename):
    """创建首页图标"""
    img = Image.new('RGBA', (81, 81), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)
    
    # 绘制房子形状
    # 屋顶
    draw.polygon([(40, 12), (12, 38), (68, 38)], outline=color, width=3)
    # 房身
    draw.rectangle([18, 38, 62, 68], outline=color, width=3)
    # 门
    draw.rectangle([34, 48, 46, 68], outline=color, width=2)
    
    img.save(filename)
    print(f'首页图标已保存: {filename}')

def create_grid_icon(color, filename):
    """创建商品图标（网格）"""
    img = Image.new('RGBA', (81, 81), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)
    
    # 绘制2x2网格
    draw.rectangle([14, 14, 36, 36], outline=color, width=3)
    draw.rectangle([45, 14, 67, 36], outline=color, width=3)
    draw.rectangle([14, 45, 36, 67], outline=color, width=3)
    draw.rectangle([45, 45, 67, 67], outline=color, width=3)
    
    img.save(filename)
    print(f'商品图标已保存: {filename}')

def create_cart_icon(color, filename):
    """创建购物车图标"""
    img = Image.new('RGBA', (81, 81), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)
    
    # 购物车车身
    draw.polygon([(14, 24), (58, 24), (52, 56), (20, 56)], outline=color, width=3)
    # 车把
    draw.line([10, 24, 14, 24], fill=color, width=3)
    # 车轮
    draw.ellipse([22, 58, 32, 68], outline=color, width=3)
    draw.ellipse([44, 58, 54, 68], outline=color, width=3)
    
    img.save(filename)
    print(f'购物车图标已保存: {filename}')

def create_user_icon(color, filename):
    """创建用户图标"""
    img = Image.new('RGBA', (81, 81), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)
    
    # 头部
    draw.ellipse([28, 12, 53, 37], outline=color, width=3)
    # 身体
    draw.pieslice([16, 38, 65, 84], 180, 360, outline=color, width=3)
    
    img.save(filename)
    print(f'用户图标已保存: {filename}')

# 生成所有tabBar图标
images_dir = r'D:\workspace-java\lenscabin-platform\lenscabin-miniapp\images'

# 普通状态 - 灰色
gray = (154, 154, 154, 255)
create_home_icon(gray, os.path.join(images_dir, 'home.png'))
create_grid_icon(gray, os.path.join(images_dir, 'grid.png'))
create_tryon_icon(gray, os.path.join(images_dir, 'tryon.png'))
create_cart_icon(gray, os.path.join(images_dir, 'cart.png'))
create_user_icon(gray, os.path.join(images_dir, 'user.png'))

# 选中状态 - 黑色
black = (26, 26, 26, 255)
create_home_icon(black, os.path.join(images_dir, 'home-active.png'))
create_grid_icon(black, os.path.join(images_dir, 'grid-active.png'))
create_tryon_icon(black, os.path.join(images_dir, 'tryon-active.png'))
create_cart_icon(black, os.path.join(images_dir, 'cart-active.png'))
create_user_icon(black, os.path.join(images_dir, 'user-active.png'))

print('所有tabBar图标生成完成！')
