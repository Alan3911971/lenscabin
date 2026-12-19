SELECT COUNT(*) as total FROM lc_ai_marketing_skill;
SELECT category, COUNT(*) as count FROM lc_ai_marketing_skill GROUP BY category ORDER BY category;
SELECT skill_id, skill_name, category, status FROM lc_ai_marketing_skill LIMIT 5;
