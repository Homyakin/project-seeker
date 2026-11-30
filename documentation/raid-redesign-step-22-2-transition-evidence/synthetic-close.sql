\set ON_ERROR_STOP on
BEGIN;
DO $$
DECLARE
    quest_count integer;
    world_count integer;
BEGIN
    IF current_database() <> 'seeker_rehearsal_222' OR current_user <> 'rehearsal222' THEN
        RAISE EXCEPTION 'Wrong rehearsal target';
    END IF;
    SELECT count(*) INTO quest_count FROM launched_event le
        JOIN event e ON e.id=le.event_id WHERE e.type_id=2 AND le.status_id=0;
    SELECT count(*) INTO world_count FROM world_raid_launched WHERE status_id=1;
    IF quest_count <> 2 OR world_count <> 1 THEN
        RAISE EXCEPTION 'Unexpected synthetic prerequisite counts';
    END IF;
    UPDATE launched_event le SET status_id=3 FROM event e
        WHERE e.id=le.event_id AND e.type_id=2 AND le.status_id=0;
    GET DIAGNOSTICS quest_count = ROW_COUNT;
    UPDATE world_raid_launched SET status_id=3 WHERE status_id=1;
    GET DIAGNOSTICS world_count = ROW_COUNT;
    IF quest_count <> 2 OR world_count <> 1 THEN
        RAISE EXCEPTION 'Unexpected synthetic update counts';
    END IF;
END $$;
COMMIT;
SELECT json_build_object('syntheticPrerequisites',true,'personalQuestsMarkedSuccess',2,
    'worldResearchMarkedFinished',1,'gameplayOrRewardsExecuted',false);
