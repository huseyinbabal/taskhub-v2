-- Flyway callback, runs in the transaction of each migration. The statement timeout in application.yml is for
-- requests; building an index may take longer. LOCAL ends with the transaction, so the pooled connection keeps its limit.
SET LOCAL statement_timeout = 0;
