USE fmi_review_v32;
SELECT COUNT(*) AS winners_expected_1 FROM return_requests JOIN race_fixture ON id IN (a,b) WHERE status='APPROVED';
SELECT COUNT(*) AS history_expected_1 FROM return_request_history JOIN race_fixture ON return_request_id IN (a,b) WHERE new_status='APPROVED';
