-- Restricted business-audit capability for scoped desktop credentials. Reapplying upgrades the procedure safely.
-- Definer is the offline migration identity. No dynamic SQL, account/managed-store access or COMMIT.
DROP PROCEDURE IF EXISTS append_desktop_audit;
CREATE PROCEDURE append_desktop_audit(
    IN p_time DATETIME(6), IN p_actor BIGINT, IN p_username VARCHAR(50), IN p_role VARCHAR(20),
    IN p_action VARCHAR(40), IN p_type VARCHAR(30), IN p_object VARCHAR(64), IN p_outcome VARCHAR(20),
    IN p_before LONGTEXT, IN p_after LONGTEXT)
SQL SECURITY DEFINER
MODIFIES SQL DATA
INSERT INTO audit_logs(occurred_at,actor_user_id,actor_username,actor_role,action,object_type,object_id,outcome,before_data,after_data)
SELECT p_time,p_actor,p_username,p_role,p_action,p_type,p_object,p_outcome,p_before,p_after
<<<<<<< HEAD
WHERE p_action IN ('HOUSEHOLD_CREATE','HOUSEHOLD_UPDATE','HOUSEHOLD_HEAD_CHANGE','RESIDENT_CREATE','RESIDENT_UPDATE','RESIDENCE_CHANGE','FEE_TYPE_CREATE','FEE_TYPE_UPDATE','FEE_TYPE_DEACTIVATE','FEE_RATE_CREATE','BILLING_PERIOD_CREATE','PAYMENT_RECORD','CONTRIBUTION_CAMPAIGN_CREATE','CONTRIBUTION_RECORD','NOTICE_EXPORT','UTILITY_OBLIGATION_CREATE','UTILITY_FULL_CONFIRM')
=======
WHERE p_action IN ('HOUSEHOLD_CREATE','HOUSEHOLD_UPDATE','HOUSEHOLD_HEAD_CHANGE','RESIDENT_CREATE','RESIDENT_UPDATE','RESIDENCE_CHANGE','FEE_TYPE_CREATE','FEE_TYPE_UPDATE','FEE_TYPE_DEACTIVATE','FEE_RATE_CREATE','BILLING_PERIOD_CREATE','PAYMENT_RECORD','CONTRIBUTION_CAMPAIGN_CREATE','CONTRIBUTION_RECORD','NOTICE_EXPORT','VEHICLE_REGISTER','VEHICLE_END','VEHICLE_TRANSFER','VEHICLE_CORRECT')
>>>>>>> origin/feature/us022-api-service
  AND p_role IN ('ADMIN','ACCOUNTANT','RESIDENT')
  AND p_outcome IN ('SUCCESS','STARTED','FAILED') AND p_actor>0;
