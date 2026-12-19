with open("/www/wwwroot/lenscabin.com/index.html", "r", encoding="utf-8") as f:
    lines = f.readlines()

new_lines = []
for line in lines:
    if "function buyNow(productId) {" in line:
        new_lines.append(line)
        new_lines.append("      // 登录检查\n")
        new_lines.append("      if (!localStorage.getItem('lenscabin_token')) {\n")
        new_lines.append("        if (confirm('请先登录后再购买，是否立即登录？')) {\n")
        new_lines.append("          window.location.href = '/login.html';\n")
        new_lines.append("        }\n")
        new_lines.append("        return;\n")
        new_lines.append("      }\n")
    else:
        new_lines.append(line)

with open("/www/wwwroot/lenscabin.com/index.html", "w", encoding="utf-8") as f:
    f.writelines(new_lines)
print("修改成功")
