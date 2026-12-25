--liquibase formatted sql

--changeset manglora:010-omerga-demo-corrections context:@omerga-demo
-- Only untouched records from the first fixture need these corrections.
UPDATE hall_profiles
SET profile_data = REPLACE(
        REPLACE(profile_data, '%2C+Maharashtra+413606%2C+India', '%2C+Dharashiv%2C+Maharashtra+413606%2C+India'),
        '"Advance (%)":"25"',
        CASE WHEN profile_data LIKE '%"Food preferences":["Non-vegetarian"%' THEN
            '"Non-vegetarian food":"true","Advance (%)":"25"'
        ELSE
            '"Non-vegetarian food":"false","Advance (%)":"25"'
        END),
    version = version + 1
WHERE demo = TRUE AND version = 0
  AND profile_data NOT LIKE '%"Non-vegetarian food":%'
  AND id IN (
    '5bf33018-95e8-582b-b056-28949514699d',
    '0b3021b3-480b-5975-8226-b1402f87f7bd',
    'cb75f965-5d71-579e-8d5e-2a3e5036074d',
    '5fd11fbe-a994-5c7d-8376-d388a605bdf5',
    '06980eef-3d91-53b6-8298-b6db349eba26',
    '4ad6cb98-dcae-59d5-930c-2ebd88c81e98',
    'd04b9647-8e29-5caf-8065-97d905454dba',
    'ed117d0d-5967-55fa-9cc0-3988aa638528',
    'b69cbc28-21dc-592e-aa0d-078b48e62158',
    '72d7b300-cca9-516a-bb19-7838a0aa2c86'
  );
