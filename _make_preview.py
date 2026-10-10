# -*- coding: utf-8 -*-
"""生成创作流水线改造后的离线预览页（用假数据替换后端接口，仅用于看 UI）"""
import io, os

BASE = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(BASE, 'mod-merchant', 'src', 'main', 'resources', 'templates', 'merchant', 'ai', 'pipeline.html')
OUT = os.path.join(BASE, '创作流水线-改造预览.html')

html = io.open(SRC, encoding='utf-8').read()

shim = r"""
<script>
/* ===== 预览专用：用假数据替换后端接口，仅用于看 UI，不影响真实页面 ===== */
(function(){
  var mk = function(o){ return o; };
  var LOREM1 = "选题1｜《每天盯屏10小时，你的镜片选对了吗》\n方向：场景种草｜框架：痛点→误区→选镜建议→到店引导｜平台：小红书\n\n选题2｜《防蓝光是不是智商税？验光师说实话》\n方向：知识科普｜框架：问题→原理→结论→适用人群｜平台：抖音";
  var LOREM2 = "1. 盯屏党的救星：这副防蓝光镜片我戴了30天\n2. 配眼镜前必看：3个参数决定你戴得舒不舒服\n3. 同样是防蓝光，为什么价格差3倍？\n4. 办公族配镜避坑指南（内行人不说的秘密）\n5. 换季换镜：2026秋季近视镜选购清单";
  var LOREM3 = "每天对着电脑十小时，眼睛干涩、酸胀，下午看东西开始发虚——这不是你度数涨了，很可能是镜片没选对。\n\n这次上新的防蓝光近视镜，底色不泛黄，长时间看屏幕眼睛不容易累；1.60 折射率，度数高也不显厚，配上軽钛镜架，一整天戴下来鼻梁没有压痕。\n\n适合：办公族、学生党、经常开车的人。到店可以免费验光，验完再决定要不要配。\n\n#防蓝光眼镜 #办公族护眼 #配镜攻略 #近视镜推荐";
  var LOREM4 = "分镜1（0-5s）：办公桌前揉眼睛特写｜旁白：盯了一天屏幕，眼睛又干又涩\n分镜2（5-15s）：拿起眼镜对比｜旁白：普通镜片 vs 防蓝光，底色差别一眼看出\n分镜3（15-30s）：戴上后看屏幕｜旁白：不泛黄、不偏色，长时间看也不累\n分镜4（30-45s）：验光场景｜字幕：到店免费验光\n分镜5（45-60s）：门店门头+引导｜旁白：这副眼镜，值得你亲自来试一次\nBGM：轻快电子｜拍摄：手持微晃，真实感";
  var LOREM5 = "1. 发布时间：小红书 20:00-22:00；抖音 12:00-13:00 与 19:00-21:00\n2. 平台策略：小红书发图文+视频双版本，抖音只发竖版视频\n3. 标签：#防蓝光眼镜 #办公族护眼 #配镜攻略\n4. 互动引导：评论区问“你一天盯屏几小时”，引导到店验光\n5. 封面：眼镜平铺+手机屏幕反光，标题大字“盯屏党必看”";
  var DEMO = [
    mk({taskId:'CP8F3A21C9', title:'秋季上新防蓝光近视镜，主打长时间看屏幕的办公人群', mode:'STEP_REVIEW',
        status:'REVIEW', currentStep:3, retryCount:0, lastError:null, selectedTopic:'《每天盯屏10小时，你的镜片选对了吗》',
        videoStatus:'NONE', videoUrl:null,
        step1Output:LOREM1, step1Status:'APPROVED',
        step2Output:LOREM2, step2Status:'APPROVED',
        step3Output:LOREM3, step3Status:'REVIEW',
        step4Output:'', step4Status:'PENDING',
        step5Output:'', step5Status:'PENDING'}),
    mk({taskId:'CP21B7D0A4', title:'开学季青少年近视防控镜片推广', mode:'STEP_REVIEW',
        status:'FAILED', currentStep:1, retryCount:2, lastError:'步骤2（标题生成）失败：AI调用3次重试均失败: 上游限流',
        selectedTopic:null, videoStatus:'NONE', videoUrl:null,
        step1Output:LOREM1, step1Status:'APPROVED',
        step2Output:'', step2Status:'FAILED', step2ReviewNote:'AI调用3次重试均失败: 上游限流',
        step3Output:'', step3Status:'PENDING',
        step4Output:'', step4Status:'PENDING',
        step5Output:'', step5Status:'PENDING'}),
    mk({taskId:'CP5C11E802', title:'老花镜渐进多焦点体验活动', mode:'FINAL_REVIEW',
        status:'COMPLETED', currentStep:6, retryCount:0, lastError:null, selectedTopic:'渐进多焦点体验',
        videoStatus:'SUCCESS', videoUrl:'https://example.com/demo.mp4',
        step1Output:LOREM1, step1Status:'AUTO_APPROVED',
        step2Output:LOREM2, step2Status:'AUTO_APPROVED',
        step3Output:LOREM3, step3Status:'AUTO_APPROVED',
        step4Output:LOREM4, step4Status:'AUTO_APPROVED',
        step5Output:LOREM5, step5Status:'AUTO_APPROVED', finalContent:LOREM5}),
    mk({taskId:'CP9A00FF31', title:'太阳镜偏光片种草', mode:'STEP_REVIEW',
        status:'PENDING', currentStep:0, retryCount:0, lastError:null, selectedTopic:null,
        videoStatus:'NONE', videoUrl:null,
        step1Status:'PENDING', step2Status:'PENDING', step3Status:'PENDING', step4Status:'PENDING', step5Status:'PENDING'})
  ];
  plApi = function(method, url, body, cb){
    var m = String(url).replace('/merchant/api/ai/pipeline', '');
    setTimeout(function(){
      try{
        if(m === '/list' || m === '') { cb(DEMO); return; }
        if(m.indexOf('/publish-kit') > 0){
          cb({title:'盯屏党的救星：这副防蓝光镜片我戴了30天', content:LOREM3,
              tags:['#防蓝光眼镜','#办公族护眼','#配镜攻略'],
              videoUrl:'https://example.com/demo.mp4', videoStatus:'SUCCESS',
              suggestions:LOREM5, copyText:'标题：盯屏党的救星\n\n' + LOREM3});
          return;
        }
        if(m.indexOf('/video-status') > 0){ cb({status:'COMPLETED', videoStatus:'SUCCESS'}); return; }
        if(m.indexOf('/create') > 0){
          var t = mk({taskId:'CP' + Math.random().toString(36).slice(2,10).toUpperCase(),
            title:(body && body.title) || '新任务', mode:(body && body.mode) || 'STEP_REVIEW',
            status:'PENDING', currentStep:0, retryCount:0, lastError:null, selectedTopic:null,
            videoStatus:'NONE', videoUrl:null,
            step1Status:'PENDING', step2Status:'PENDING', step3Status:'PENDING', step4Status:'PENDING', step5Status:'PENDING'});
          DEMO.unshift(t); cb(t); return;
        }
        cb(DEMO[0]);
      }catch(e){ console.log(e); }
    }, 260);
  };
  window.addEventListener('load', function(){
    setTimeout(function(){ switchTab('pipeline'); loadPipeline(); }, 60);
    setTimeout(function(){ plOpen('CP8F3A21C9'); }, 700);
  });
})();
</script>
</body>"""

html = html.replace('</body>', shim, 1)
io.open(OUT, 'w', encoding='utf-8').write(html)
print('[OK] 预览页已生成:', OUT)
