SELECT task_id, mode, status, current_step,
  LEFT(IFNULL(step1_output,''),60) AS s1,
  LEFT(IFNULL(step2_output,''),60) AS s2,
  LEFT(IFNULL(step3_output,''),60) AS s3,
  LEFT(IFNULL(step4_output,''),60) AS s4,
  LEFT(IFNULL(step5_output,''),60) AS s5,
  step1_status AS s1st, step2_status AS s2st, step3_status AS s3st, step4_status AS s4st, step5_status AS s5st,
  video_status, video_url, updated_at
FROM lc_ai_content_pipeline WHERE task_id='CP7D38558E'\G
