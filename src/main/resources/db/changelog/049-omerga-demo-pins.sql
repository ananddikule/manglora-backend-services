--liquibase formatted sql

--changeset manglora:052-omerga-demo-pins context:@omerga-demo
-- Fictional points for the original Omerga examples only. No geocoding or private addresses.
-- Most original rows have version 0. The old hall correction (010) also produced version 1
-- rows, so check their corrected fixture length and name before applying this update.

UPDATE hall_profiles
SET profile_data = REPLACE(profile_data, '"fields":{',
        '"fields":{"Latitude":"' || pins.lat || '","Longitude":"' || pins.lng || '",'),
    version = version + 1
FROM (VALUES
    (UUID '5bf33018-95e8-582b-b056-28949514699d', '17.839157', '76.629613', 18255, 'Parijat Celebration Hall · Demo'),
    (UUID '0b3021b3-480b-5975-8226-b1402f87f7bd', '17.853048', '76.625643', 18248, 'Indrayani Garden · Demo'),
    (UUID 'cb75f965-5d71-579e-8d5e-2a3e5036074d', '17.839622', '76.621981', 18256, 'Kesar Courtyard · Demo'),
    (UUID '5fd11fbe-a994-5c7d-8376-d388a605bdf5', '17.832284', '76.618002', 18251, 'Swarangan Banquets · Demo'),
    (UUID '06980eef-3d91-53b6-8298-b6db349eba26', '17.828298', '76.629894', 18218, 'Nilaya Wedding Retreat · Demo'),
    (UUID '4ad6cb98-dcae-59d5-930c-2ebd88c81e98', '17.837209', '76.628401', 18214, 'Aamrai Orchard · Demo'),
    (UUID 'd04b9647-8e29-5caf-8065-97d905454dba', '17.850808', '76.625990', 18341, 'Suvarna Pavilion · Demo'),
    (UUID 'ed117d0d-5967-55fa-9cc0-3988aa638528', '17.838089', '76.623732', 18254, 'Mogra Angan · Demo'),
    (UUID 'b69cbc28-21dc-592e-aa0d-078b48e62158', '17.832141', '76.620376', 18276, 'Rangotsav Palace · Demo'),
    (UUID '72d7b300-cca9-516a-bb19-7838a0aa2c86', '17.829609', '76.631834', 18204, 'Chandani Terrace · Demo')
) AS pins(profile_id, lat, lng, expected_length, expected_name)
WHERE id = pins.profile_id AND demo = TRUE AND (version = 0 OR (version = 1 AND CHAR_LENGTH(profile_data) = pins.expected_length
        AND profile_data LIKE '%"Business name":"' || pins.expected_name || '"%'))
  AND profile_data LIKE '{"fields":{%"City / village":"Omerga"%'
  AND profile_data LIKE '%"State":"Maharashtra"%'
  AND profile_data NOT LIKE '%"Latitude"%'
  AND profile_data NOT LIKE '%"Longitude"%';

UPDATE photographer_profiles
SET profile_data = REPLACE(profile_data, '"fields":{',
        '"fields":{"Latitude":"' || pins.lat || '","Longitude":"' || pins.lng || '",'),
    version = version + 1
FROM (VALUES
    (UUID '5d73c86f-8b35-59f3-bc96-615be5c9678c', '17.839740', '76.628093'),
    (UUID 'd7526558-d046-5a0c-96df-71d79327e351', '17.852591', '76.624076'),
    (UUID '6daeb8a8-bd24-5d6b-8c09-6ac4b23f98a6', '17.838329', '76.621066'),
    (UUID '7756a5f1-d61a-5842-9cb8-0e1a3464b812', '17.830731', '76.618146'),
    (UUID 'cf6b5ae4-bc25-5781-879e-77553a8c9b8e', '17.827177', '76.631033'),
    (UUID '951f44d8-6010-5d23-b166-01d7da866094', '17.840394', '76.630457'),
    (UUID '62c42532-7146-580c-a20a-0f888e446607', '17.854515', '76.625480'),
    (UUID '6f881941-ae0c-558e-b254-86460dfa9592', '17.840665', '76.620884'),
    (UUID 'eed92ccc-9d40-535e-a8c0-60a37858fc58', '17.832438', '76.616460'),
    (UUID 'aef6910b-7230-525c-8b4d-b491a75a51a8', '17.827494', '76.628594')
) AS pins(profile_id, lat, lng)
WHERE id = pins.profile_id AND demo = TRUE AND version = 0
  AND profile_data LIKE '{"fields":{%"City / village":"Omerga"%'
  AND profile_data LIKE '%"State":"Maharashtra"%'
  AND profile_data NOT LIKE '%"Latitude"%'
  AND profile_data NOT LIKE '%"Longitude"%';

UPDATE mehendi_profiles
SET profile_data = REPLACE(profile_data, '"fields":{',
        '"fields":{"Latitude":"' || pins.lat || '","Longitude":"' || pins.lng || '",'),
    version = version + 1
FROM (VALUES
    (UUID 'b6f6a29c-4c8f-5ada-b543-caafd0043864', '17.838243', '76.628846'),
    (UUID '3f70b909-f3ed-57cb-972e-a7488565f573', '17.851879', '76.625652'),
    (UUID 'eeb49f5f-9a39-503b-8feb-22f16299614b', '17.838719', '76.622761'),
    (UUID '6738453c-f8ca-5e79-8b89-b6e4901da749', '17.832049', '76.619205'),
    (UUID '606184cc-f43f-5bfe-a14b-3e610db36cd1', '17.828836', '76.630985'),
    (UUID '6f15edb2-a3aa-5cdf-9ac2-d6a9681aeceb', '17.839338', '76.626578'),
    (UUID 'f52f6bbd-45bc-5548-b88b-03991ab3f166', '17.851371', '76.623164'),
    (UUID 'e9e377e4-4b75-5ff3-b0bb-87eceab363e5', '17.836835', '76.621164'),
    (UUID 'daf1b0b2-46a7-51d1-8b77-8aee0cb70e69', '17.829629', '76.619210'),
    (UUID '45b1eeff-480a-5d1f-bb90-30bcd81b2148', '17.826958', '76.632589')
) AS pins(profile_id, lat, lng)
WHERE id = pins.profile_id AND demo = TRUE AND version = 0
  AND profile_data LIKE '{"fields":{%"City / village":"Omerga"%'
  AND profile_data LIKE '%"State":"Maharashtra"%'
  AND profile_data NOT LIKE '%"Latitude"%'
  AND profile_data NOT LIKE '%"Longitude"%';

UPDATE decorator_profiles
SET profile_data = REPLACE(profile_data, '"fields":{',
        '"fields":{"Latitude":"' || pins.lat || '","Longitude":"' || pins.lng || '",'),
    version = version + 1
FROM (VALUES
    (UUID 'b0e403db-636d-551f-a412-95dfcceafac2', '17.839928', '76.629383'),
    (UUID '5fedd34e-f1d1-5e94-89c3-676bb07bfaad', '17.853509', '76.624955'),
    (UUID 'ea60afd7-63b0-55e5-97d3-03260b807342', '17.839569', '76.621141'),
    (UUID '70de6438-982b-522f-bfcb-b2697ddd4cfc', '17.831740', '76.617384'),
    (UUID '210b0aa2-0056-56aa-8908-9e7639c8cc1b', '17.827505', '76.629774'),
    (UUID '5fd25443-d674-5df7-b407-2c44471e2917', '17.837580', '76.630283'),
    (UUID '606af6f9-4858-5bf2-96c0-037b68738448', '17.852223', '76.627207'),
    (UUID '7b2e4f88-5d07-5681-b6c5-6ddd9071733c', '17.839917', '76.623742'),
    (UUID '6345a5b6-52f5-5c47-88ae-e06137a12d15', '17.833568', '76.619175'),
    (UUID '233e9392-3838-5e94-943b-9322c3c15f43', '17.829998', '76.629957')
) AS pins(profile_id, lat, lng)
WHERE id = pins.profile_id AND demo = TRUE AND version = 0
  AND profile_data LIKE '{"fields":{%"City / village":"Omerga"%'
  AND profile_data LIKE '%"State":"Maharashtra"%'
  AND profile_data NOT LIKE '%"Latitude"%'
  AND profile_data NOT LIKE '%"Longitude"%';

UPDATE caterer_profiles
SET profile_data = REPLACE(profile_data, '"fields":{',
        '"fields":{"Latitude":"' || pins.lat || '","Longitude":"' || pins.lng || '",'),
    version = version + 1
FROM (VALUES
    (UUID '8f46cb7b-0122-52c3-847a-9f01191e93e3', '17.838978', '76.627701'),
    (UUID 'aaf2d829-d71e-5076-8788-1401cbb201cd', '17.851764', '76.624275'),
    (UUID '8d95c8d1-266c-5f97-a8e2-acd5112f2727', '17.837806', '76.621767'),
    (UUID 'cad5af06-ad40-5ed2-a736-eeb71d0ce35f', '17.830745', '76.619037'),
    (UUID 'dedff4b7-c4d9-5abd-8eab-05cf754f80fc', '17.827721', '76.631717'),
    (UUID 'a8179a27-6e48-5e65-9f31-ff936a5c3d82', '17.841351', '76.628761'),
    (UUID '38837c47-6b85-58e6-9e94-c7d31d8d6808', '17.854243', '76.623529'),
    (UUID '2e4b9b6e-2709-5e83-b716-c2b9aa296a93', '17.839285', '76.619548'),
    (UUID '8d37c937-46ce-5ff3-8196-6df7ea1e2c65', '17.830566', '76.616334'),
    (UUID '0655cae0-cfd4-5a98-9844-2c91e64d9cdf', '17.825964', '76.629734')
) AS pins(profile_id, lat, lng)
WHERE id = pins.profile_id AND demo = TRUE AND version = 0
  AND profile_data LIKE '{"fields":{%"City / village":"Omerga"%'
  AND profile_data LIKE '%"State":"Maharashtra"%'
  AND profile_data NOT LIKE '%"Latitude"%'
  AND profile_data NOT LIKE '%"Longitude"%';

UPDATE makeup_profiles
SET profile_data = REPLACE(profile_data, '"fields":{',
        '"fields":{"Latitude":"' || pins.lat || '","Longitude":"' || pins.lng || '",'),
    version = version + 1
FROM (VALUES
    (UUID '06f5bbd2-9650-58f9-ae2b-7709dfdd2924', '17.838578', '76.629719'),
    (UUID '19bf07f7-2307-5c46-9717-3024a7efefd0', '17.852661', '76.626109'),
    (UUID '23e6d81f-3d5e-51b1-9a94-afdb4033d312', '17.839601', '76.622599'),
    (UUID '0666ddb9-991f-5855-bf0a-87fe95047b4c', '17.832637', '76.618496'),
    (UUID 'ed32a96b-022b-59a1-8730-840398d3d943', '17.828868', '76.630045'),
    (UUID '2e161df8-560e-5a82-858b-08e28d8eb8f0', '17.837498', '76.627167'),
    (UUID '31c2b282-60ff-5c96-b105-22d08e6ab5d0', '17.850294', '76.624839'),
    (UUID '4034952b-f0ff-54d9-b6de-543a70ac39eb', '17.837001', '76.623178'),
    (UUID '7854da34-fc7d-524f-b919-4734b0b32a00', '17.830964', '76.620665'),
    (UUID '0eb5231d-948a-5e4b-9b6a-5ea33589280c', '17.828867', '76.632838')
) AS pins(profile_id, lat, lng)
WHERE id = pins.profile_id AND demo = TRUE AND version = 0
  AND profile_data LIKE '{"fields":{%"City / village":"Omerga"%'
  AND profile_data LIKE '%"State":"Maharashtra"%'
  AND profile_data NOT LIKE '%"Latitude"%'
  AND profile_data NOT LIKE '%"Longitude"%';

UPDATE bride_groom_profiles
SET profile_data = REPLACE(profile_data, '"fields":{',
        '"fields":{"Latitude":"' || pins.lat || '","Longitude":"' || pins.lng || '",'),
    version = version + 1
FROM (VALUES
    (UUID '563a39b6-486b-56e3-a18b-f461381e1c09', '17.840251', '76.628453'),
    (UUID '3e795dee-c1b1-5ff9-ade4-64634863de01', '17.853204', '76.624018'),
    (UUID 'dc1514b9-eeba-56fb-9051-0ce88e220276', '17.838770', '76.620615'),
    (UUID 'f52474b4-e8ef-593f-942b-630b9994c902', '17.830804', '76.617504'),
    (UUID '6a37f98e-7fcc-5e64-b327-8d3b499cd6ac', '17.826850', '76.630486'),
    (UUID 'ed5c87ed-457b-5c2c-816b-5d280ee5c5ab', '17.839359', '76.631172'),
    (UUID 'fe9be5e8-9245-52a4-833b-b91b128c9ff1', '17.854139', '76.626721'),
    (UUID 'd2e3071d-d07c-54d8-923d-41573c25fa6d', '17.841116', '76.622097'),
    (UUID 'b2c8b1d1-5909-526f-a315-7226e8def6b2', '17.833514', '76.617104'),
    (UUID '7b01e488-69d2-598c-970d-2692ef1fcf82', '17.828717', '76.628383')
) AS pins(profile_id, lat, lng)
WHERE id = pins.profile_id AND demo = TRUE AND version = 0
  AND profile_data LIKE '{"fields":{%"City / village":"Omerga"%'
  AND profile_data LIKE '%"State":"Maharashtra"%'
  AND profile_data NOT LIKE '%"Latitude"%'
  AND profile_data NOT LIKE '%"Longitude"%';

UPDATE dj_sound_profiles
SET profile_data = REPLACE(profile_data, '"fields":{',
        '"fields":{"Latitude":"' || pins.lat || '","Longitude":"' || pins.lng || '",'),
    version = version + 1
FROM (VALUES
    (UUID '9e8efea2-dd9e-5287-be82-13b6330cc164', '17.838103', '76.628187'),
    (UUID 'da461f22-2b55-576e-ad8d-ad0acc683517', '17.851375', '76.625232'),
    (UUID '58d97b67-1072-56fb-ae06-b825b6882de8', '17.838076', '76.622768'),
    (UUID 'fbca0396-3daa-5282-8b82-26a0d1c9a86c', '17.831554', '76.619636'),
    (UUID '26b20e87-ee48-5360-a566-26554fc2e4a7', '17.828709', '76.631647'),
    (UUID 'e62c8866-146c-570b-8825-e8279b18a0b8', '17.840589', '76.626796'),
    (UUID 'eccb4358-bae3-5915-9e36-f05229d71352', '17.852474', '76.622506'),
    (UUID '93b20655-38a2-53f4-b38c-1b6ba5610be8', '17.837299', '76.619923'),
    (UUID '5123a578-56ca-5f2e-b11f-999956fbc914', '17.829246', '76.617939'),
    (UUID 'cee5d10e-3c60-5358-92fb-d2986405bab5', '17.825899', '76.631855')
) AS pins(profile_id, lat, lng)
WHERE id = pins.profile_id AND demo = TRUE AND version = 0
  AND profile_data LIKE '{"fields":{%"City / village":"Omerga"%'
  AND profile_data LIKE '%"State":"Maharashtra"%'
  AND profile_data NOT LIKE '%"Latitude"%'
  AND profile_data NOT LIKE '%"Longitude"%';

UPDATE florist_profiles
SET profile_data = REPLACE(profile_data, '"fields":{',
        '"fields":{"Latitude":"' || pins.lat || '","Longitude":"' || pins.lng || '",'),
    version = version + 1
FROM (VALUES
    (UUID '9efcfdb1-7cde-5ab1-aef8-c209a105ba84', '17.839583', '76.629987'),
    (UUID 'fbed74f7-8824-551f-8aa2-5b82fa1b0b47', '17.853603', '76.625652'),
    (UUID 'ac0a9f1a-0ad3-52e8-a944-a794247f64dd', '17.840059', '76.621621'),
    (UUID '27b2e744-faf6-5ea7-8304-29e135ddaed3', '17.832408', '76.617433'),
    (UUID '7e71175e-7dcf-5dd0-aa0e-848d3075ab0e', '17.828054', '76.629370'),
    (UUID 'e982b896-1752-539d-bf09-25b0c382656c', '17.836784', '76.629205'),
    (UUID '2aacb161-e562-5c02-b575-faa1c0517d97', '17.850959', '76.626895'),
    (UUID '585da11c-bb82-5f21-84e1-70e9329f0ffd', '17.838749', '76.624336'),
    (UUID '49248e5d-2e3e-50a4-b91c-222dd3ab36cb', '17.833016', '76.620409'),
    (UUID 'd80b5a29-2713-5fbb-86b7-eda418ef0944', '17.830308', '76.631281')
) AS pins(profile_id, lat, lng)
WHERE id = pins.profile_id AND demo = TRUE AND version = 0
  AND profile_data LIKE '{"fields":{%"City / village":"Omerga"%'
  AND profile_data LIKE '%"State":"Maharashtra"%'
  AND profile_data NOT LIKE '%"Latitude"%'
  AND profile_data NOT LIKE '%"Longitude"%';

UPDATE tent_profiles
SET profile_data = REPLACE(profile_data, '"fields":{',
        '"fields":{"Latitude":"' || pins.lat || '","Longitude":"' || pins.lng || '",'),
    version = version + 1
FROM (VALUES
    (UUID '24a5c170-5576-50a1-b047-b4dba4deb0b0', '17.839651', '76.627504'),
    (UUID '726892b5-37aa-5e75-b373-f150c8b0c0ab', '17.852169', '76.623677'),
    (UUID 'fe626dad-6f84-5615-aac2-ac7a11defb80', '17.837762', '76.621035'),
    (UUID '24857a6e-c0db-536c-97d6-22b0ff885ec6', '17.830272', '76.618496'),
    (UUID '6a9737fa-022a-57b1-9f04-94251aa0c066', '17.827031', '76.631609'),
    (UUID '66f835ce-86c0-56e4-8e65-ca4d2432b75b', '17.841237', '76.630151'),
    (UUID '48877c31-d71a-5d68-9e82-76ac13359a0b', '17.854986', '76.624685'),
    (UUID 'd77b3d37-e798-5d88-8f5f-b0fe3780767b', '17.840555', '76.619955'),
    (UUID 'fff4ed9f-c102-54b2-98f6-6d1f313f797a', '17.831796', '76.615810'),
    (UUID '8e350cd9-d79c-5311-8ba5-dc43f3eddbcf', '17.826606', '76.628513')
) AS pins(profile_id, lat, lng)
WHERE id = pins.profile_id AND demo = TRUE AND version = 0
  AND profile_data LIKE '{"fields":{%"City / village":"Omerga"%'
  AND profile_data LIKE '%"State":"Maharashtra"%'
  AND profile_data NOT LIKE '%"Latitude"%'
  AND profile_data NOT LIKE '%"Longitude"%';

UPDATE furniture_profiles
SET profile_data = REPLACE(profile_data, '"fields":{',
        '"fields":{"Latitude":"' || pins.lat || '","Longitude":"' || pins.lng || '",'),
    version = version + 1
FROM (VALUES
    (UUID 'b0cea46e-7009-5a57-abd8-023baa043ba4', '17.837935', '76.629363'),
    (UUID '51205124-3b6a-5f63-a08f-1e3469783698', '17.851949', '76.626257'),
    (UUID '97d57936-d7ec-57a7-886e-f293042eaf92', '17.839136', '76.623185'),
    (UUID 'e789afb0-6726-51b9-adf9-bb19c88c251d', '17.832627', '76.619259'),
    (UUID '77ff9a2f-1dcc-5151-9bac-bb25edb51efa', '17.829318', '76.630645'),
    (UUID 'bc94ae51-9ddd-52ff-bb54-431941257299', '17.838502', '76.626207'),
    (UUID '997d7346-b8ee-5409-948f-2dd49e685394', '17.850499', '76.623429'),
    (UUID '5b785a0e-3d43-53af-9e62-3e20d6fb1cde', '17.836316', '76.621946'),
    (UUID '03c74177-8c8a-5801-910c-cad189b09ab4', '17.829694', '76.620161'),
    (UUID 'cb6159ae-15b9-5415-8f3b-4195d5b15ff3', '17.827578', '76.633286')
) AS pins(profile_id, lat, lng)
WHERE id = pins.profile_id AND demo = TRUE AND version = 0
  AND profile_data LIKE '{"fields":{%"City / village":"Omerga"%'
  AND profile_data LIKE '%"State":"Maharashtra"%'
  AND profile_data NOT LIKE '%"Latitude"%'
  AND profile_data NOT LIKE '%"Longitude"%';

UPDATE transport_profiles
SET profile_data = REPLACE(profile_data, '"fields":{',
        '"fields":{"Latitude":"' || pins.lat || '","Longitude":"' || pins.lng || '",'),
    version = version + 1
FROM (VALUES
    (UUID 'f8aa5196-4e99-53ab-9540-c0d1c16ce567', '17.840496', '76.629203'),
    (UUID '8cedd82f-810a-5d36-93b2-2aa4e776b429', '17.853843', '76.624439'),
    (UUID '8d191615-1522-5387-8a08-5b483cb5bd68', '17.839519', '76.620520'),
    (UUID '251b17ad-fb71-5659-bf3c-bbfd056b5e34', '17.831329', '76.616934'),
    (UUID '4889bb1b-529f-5925-bcfd-07855c61c853', '17.826917', '76.629696'),
    (UUID '22c7b3f6-a189-5293-95ce-a80704d80cf6', '17.837973', '76.631162'),
    (UUID 'e5efbf3b-3397-5f36-b28c-cf796a96aae8', '17.853055', '76.627630'),
    (UUID 'e3f00290-0f25-55ce-a82b-cd5b6b45d9d6', '17.840817', '76.623520'),
    (UUID '407d6e3b-5df8-582e-b0de-322d0a30b597', '17.834135', '76.618408'),
    (UUID '6cc54ac0-8bc9-5b7c-a6a8-0a18fe00b87d', '17.829979', '76.628985')
) AS pins(profile_id, lat, lng)
WHERE id = pins.profile_id AND demo = TRUE AND version = 0
  AND profile_data LIKE '{"fields":{%"City / village":"Omerga"%'
  AND profile_data LIKE '%"State":"Maharashtra"%'
  AND profile_data NOT LIKE '%"Latitude"%'
  AND profile_data NOT LIKE '%"Longitude"%';

UPDATE accommodation_profiles
SET profile_data = REPLACE(profile_data, '"fields":{',
        '"fields":{"Latitude":"' || pins.lat || '","Longitude":"' || pins.lng || '",'),
    version = version + 1
FROM (VALUES
    (UUID 'dfde04b4-1e25-51d2-b17e-7c2ca010f241', '17.838426', '76.627437'),
    (UUID '664bbdae-74af-560c-8ba1-13e477cc5d10', '17.851177', '76.624435'),
    (UUID 'e88a308d-311e-57ee-bac6-883a2c61de43', '17.837446', '76.622280'),
    (UUID 'b4caa96e-3101-526c-972d-fce035fd3312', '17.830772', '76.619673'),
    (UUID '1bee6baf-b3c3-5ba3-a234-edb536ac67d0', '17.828124', '76.632194'),
    (UUID '2d28278d-5639-501b-9921-2f50de5aafe2', '17.841623', '76.627814'),
    (UUID 'ead668ac-4b6f-5518-b39e-4f3952eb72bc', '17.853887', '76.622614'),
    (UUID '03a61946-d838-50dd-8144-2a81ed7b4f40', '17.838461', '76.619072'),
    (UUID 'fed29c55-2bb9-5079-9539-d494c18bc011', '17.829640', '76.616509'),
    (UUID 'a63557d5-bfc3-5da2-a5eb-d0d90fa3dd53', '17.825349', '76.630483')
) AS pins(profile_id, lat, lng)
WHERE id = pins.profile_id AND demo = TRUE AND version = 0
  AND profile_data LIKE '{"fields":{%"City / village":"Omerga"%'
  AND profile_data LIKE '%"State":"Maharashtra"%'
  AND profile_data NOT LIKE '%"Latitude"%'
  AND profile_data NOT LIKE '%"Longitude"%';

UPDATE cake_profiles
SET profile_data = REPLACE(profile_data, '"fields":{',
        '"fields":{"Latitude":"' || pins.lat || '","Longitude":"' || pins.lng || '",'),
    version = version + 1
FROM (VALUES
    (UUID '245b0ef7-10c7-5df2-9862-df3adb83a8d9', '17.838833', '76.630313'),
    (UUID '06740f14-8261-5ce4-98a4-d768534df435', '17.853215', '76.626402'),
    (UUID 'a2ebe512-0b6c-5b4d-bb19-b5872fd70585', '17.840206', '76.622460'),
    (UUID '3cff203e-1ee6-56bb-982f-d12ea11cd579', '17.833025', '76.617988'),
    (UUID '5eb8b4c0-1e85-5d06-b749-d406a079ed9f', '17.828865', '76.629393'),
    (UUID 'bfb34636-6de1-55ac-91b5-4f65b5c5b3b1', '17.836679', '76.627689'),
    (UUID '84162fe1-1b1d-5f6d-a19e-9703e300ede0', '17.849970', '76.625786'),
    (UUID 'fe39ccfe-79f9-5d54-a07c-7314405fd6f7', '17.837316', '76.624128'),
    (UUID '72e29ec9-f3a8-5afc-86f7-2320ff1c9319', '17.831778', '76.621196'),
    (UUID 'fb6cce51-156d-5ebc-aebf-556b33a91b21', '17.829817', '76.632711')
) AS pins(profile_id, lat, lng)
WHERE id = pins.profile_id AND demo = TRUE AND version = 0
  AND profile_data LIKE '{"fields":{%"City / village":"Omerga"%'
  AND profile_data LIKE '%"State":"Maharashtra"%'
  AND profile_data NOT LIKE '%"Latitude"%'
  AND profile_data NOT LIKE '%"Longitude"%';

UPDATE dessert_profiles
SET profile_data = REPLACE(profile_data, '"fields":{',
        '"fields":{"Latitude":"' || pins.lat || '","Longitude":"' || pins.lng || '",'),
    version = version + 1
FROM (VALUES
    (UUID '8cab5812-b0a8-568a-a1ab-43261a59ddf2', '17.840437', '76.627816'),
    (UUID 'bfeebb55-897f-5d85-8a23-830438fb261e', '17.852967', '76.623400'),
    (UUID '90d7a970-a860-5b6f-8d0d-5204f59a05c6', '17.838216', '76.620291'),
    (UUID 'c79412db-ab2c-505a-afcc-84d361ba644b', '17.830180', '76.617619'),
    (UUID '49670517-6789-5f32-a559-1f88a14debe5', '17.826434', '76.630988'),
    (UUID '4424f865-9670-5b9a-acfc-22ab30fc6827', '17.840317', '76.631364'),
    (UUID '62b3a1f1-fabe-53b3-9807-4e4fdd64d73d', '17.854998', '76.626236'),
    (UUID '7cfd727e-dd60-5a38-a6d1-bb0a2da8fa80', '17.841493', '76.621152'),
    (UUID '3fb73721-c753-5e83-8ff1-30f409bda8f7', '17.833242', '76.616120'),
    (UUID '6936637b-05ae-5cee-9b08-49f22792b348', '17.827916', '76.627798')
) AS pins(profile_id, lat, lng)
WHERE id = pins.profile_id AND demo = TRUE AND version = 0
  AND profile_data LIKE '{"fields":{%"City / village":"Omerga"%'
  AND profile_data LIKE '%"State":"Maharashtra"%'
  AND profile_data NOT LIKE '%"Latitude"%'
  AND profile_data NOT LIKE '%"Longitude"%';

UPDATE anchor_profiles
SET profile_data = REPLACE(profile_data, '"fields":{',
        '"fields":{"Public service point":"Omerga (sample)","Latitude":"' || pins.lat || '","Longitude":"' || pins.lng || '",'),
    version = version + 1
FROM (VALUES
    (UUID '336e373c-4cc9-5cb2-80ae-0416d1928e76', '17.837552', '76.628544'),
    (UUID '60d16b27-bdfb-57b1-a773-756ba7b8fd24', '17.851160', '76.625874'),
    (UUID '20a39d9c-3c32-57d9-971d-78e6e9c74edf', '17.838293', '76.623409'),
    (UUID 'cbcbcb52-1590-571a-9ee0-daf9d723370d', '17.832106', '76.619991'),
    (UUID 'fadc43d2-28db-5e85-97fb-0421b2eea3c2', '17.829351', '76.631557'),
    (UUID '2538f88a-fbd5-57f7-904c-69741782f8ef', '17.839990', '76.625966'),
    (UUID '715dc0a2-78b3-5189-8082-09d00e022fa0', '17.851511', '76.622258'),
    (UUID '10527508-c830-58d9-851d-0e1b2ea77f03', '17.836401', '76.620366'),
    (UUID '4a86a581-1fc2-5002-a0f9-a12347c1871b', '17.828814', '76.618877'),
    (UUID 'f54e50ac-7f7b-54af-93cd-0ec2299c468a', '17.826126', '76.632870')
) AS pins(profile_id, lat, lng)
WHERE id = pins.profile_id AND demo = TRUE AND version = 0
  AND profile_data LIKE '{"fields":{%"City / village":"Omerga"%'
  AND profile_data LIKE '%"State":"Maharashtra"%'
  AND profile_data NOT LIKE '%"Latitude"%'
  AND profile_data NOT LIKE '%"Longitude"%'
  AND profile_data NOT LIKE '%"Public service point"%';

UPDATE printing_profiles
SET profile_data = REPLACE(profile_data, '"fields":{',
        '"fields":{"Latitude":"' || pins.lat || '","Longitude":"' || pins.lng || '",'),
    version = version + 1
FROM (VALUES
    (UUID 'b91a66ae-4006-5612-943a-98def4784c7a', '17.840235', '76.630106'),
    (UUID '494669b4-0a68-5463-8949-ad9a705bb532', '17.854181', '76.625313'),
    (UUID 'fe733519-79c8-559b-a8d5-8c1fc5e7f6b8', '17.840306', '76.620975'),
    (UUID 'e19cc90f-dc3d-50c0-81bb-366941b4cdce', '17.832213', '76.616768'),
    (UUID '37ed0b7a-9e86-5410-a0d5-fa4a80cdbc84', '17.827504', '76.628982'),
    (UUID '37c69690-249a-5a3d-8ac4-afe6637a415b', '17.836699', '76.630261'),
    (UUID '184a70ce-5e27-583a-a033-8e5c10cc7739', '17.851526', '76.627772'),
    (UUID 'fb03dd91-1705-563e-adf9-954da4ea790a', '17.839714', '76.624643'),
    (UUID '54e094ac-fade-5076-a87b-cdcc235eecbc', '17.833950', '76.620009'),
    (UUID '7d2e9197-e04f-5be5-b612-fd179108e9b9', '17.830794', '76.630353')
) AS pins(profile_id, lat, lng)
WHERE id = pins.profile_id AND demo = TRUE AND version = 0
  AND profile_data LIKE '{"fields":{%"City / village":"Omerga"%'
  AND profile_data LIKE '%"State":"Maharashtra"%'
  AND profile_data NOT LIKE '%"Latitude"%'
  AND profile_data NOT LIKE '%"Longitude"%';

UPDATE firecracker_profiles
SET profile_data = REPLACE(profile_data, '"fields":{',
        '"fields":{"Latitude":"' || pins.lat || '","Longitude":"' || pins.lng || '",'),
    version = version + 1
FROM (VALUES
    (UUID '643a5bff-ce6b-5315-8fbd-e0fdfb4b0b43', '17.839228', '76.626949'),
    (UUID 'b7ca2917-a4eb-5d0b-8e5d-f442cadae1ed', '17.851508', '76.623525'),
    (UUID 'dfccb7be-0627-502c-aec3-e100c1d63870', '17.837158', '76.621354'),
    (UUID 'b7fc09b5-35f8-5391-9195-dc7a3952c476', '17.829994', '76.619144'),
    (UUID '68c3d1a4-8ec4-59fd-ad66-43305ef49409', '17.827202', '76.632297'),
    (UUID 'f9baa859-c7c2-5ae2-b525-4f66bcb890b9', '17.841985', '76.629414'),
    (UUID '6b9f7dda-6899-5cea-b39a-d2e15283ed64', '17.855127', '76.623617'),
    (UUID '242ee8ab-e2e8-5e3a-af1f-20c017bd94f6', '17.840025', '76.619032'),
    (UUID '8c6dbf82-a159-5a2d-84b4-a96db19683ff', '17.830832', '76.615443'),
    (UUID 'd223708c-1836-5ca6-9d7a-0001b12ea7d7', '17.825637', '76.628866')
) AS pins(profile_id, lat, lng)
WHERE id = pins.profile_id AND demo = TRUE AND version = 0
  AND profile_data LIKE '{"fields":{%"City / village":"Omerga"%'
  AND profile_data LIKE '%"State":"Maharashtra"%'
  AND profile_data NOT LIKE '%"Latitude"%'
  AND profile_data NOT LIKE '%"Longitude"%';
