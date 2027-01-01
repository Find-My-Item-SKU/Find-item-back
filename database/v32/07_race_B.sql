USE fmi_review_v32;
SELECT b,admin_id INTO @rid,@admin FROM race_fixture;
START TRANSACTION;
CALL s32_approve(@rid,@admin,'review');
-- Expected 1062. Run ROLLBACK manually if the client stopped.
ROLLBACK;
