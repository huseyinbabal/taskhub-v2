-- The default task list reads the newest tasks of a project. This index returns them in order (scanned backwards),
-- instead of sorting every task of the project. It also covers what ix_tasks_project_id did.
CREATE INDEX ix_tasks_project_id_created_at ON tasks (project_id, created_at, id);
DROP INDEX ix_tasks_project_id;
