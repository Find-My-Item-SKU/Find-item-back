USE fmi_review_v32;
SELECT a,admin_id INTO @rid,@admin FROM race_fixture;
START TRANSACTION;
CALL s32_approve(@rid,@admin,'review');
SELECT SLEEP(8);
COMMIT;
