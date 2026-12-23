CREATE TABLE households (
  id TEXT PRIMARY KEY NOT NULL,
  mutation_count INTEGER NOT NULL DEFAULT 0 CHECK (mutation_count >= 0)
);
CREATE TABLE devices (
  id TEXT PRIMARY KEY NOT NULL,
  household_id TEXT NOT NULL REFERENCES households(id) ON DELETE CASCADE,
  token_hash TEXT NOT NULL UNIQUE,
  name TEXT NOT NULL,
  role TEXT NOT NULL CHECK (role IN ('owner','member')),
  rate_window INTEGER NOT NULL DEFAULT 0,
  rate_count INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX devices_household ON devices(household_id);
CREATE UNIQUE INDEX one_owner ON devices(household_id) WHERE role='owner';
CREATE TABLE invites (
  token_hash TEXT PRIMARY KEY NOT NULL,
  household_id TEXT NOT NULL REFERENCES households(id) ON DELETE CASCADE,
  expires_at INTEGER NOT NULL
);
CREATE INDEX invites_household ON invites(household_id);
CREATE TABLE pairing_limits (
  key TEXT PRIMARY KEY NOT NULL,
  window INTEGER NOT NULL,
  count INTEGER NOT NULL
);
CREATE INDEX pairing_window ON pairing_limits(window);
CREATE TABLE lists (
  household_id TEXT NOT NULL REFERENCES households(id) ON DELETE CASCADE,
  id TEXT NOT NULL,
  name TEXT NOT NULL,
  deleted INTEGER NOT NULL DEFAULT 0 CHECK (deleted IN (0,1)),
  PRIMARY KEY (household_id,id)
);
CREATE TABLE items (
  household_id TEXT NOT NULL,
  list_id TEXT NOT NULL,
  id TEXT NOT NULL,
  name TEXT NOT NULL,
  quantity TEXT NOT NULL,
  note TEXT NOT NULL,
  checked INTEGER NOT NULL CHECK (checked IN (0,1)),
  position INTEGER NOT NULL,
  deleted INTEGER NOT NULL DEFAULT 0 CHECK (deleted IN (0,1)),
  PRIMARY KEY (household_id,id),
  FOREIGN KEY (household_id,list_id) REFERENCES lists(household_id,id) ON DELETE CASCADE
);
CREATE INDEX items_list ON items(household_id,list_id);
CREATE TABLE mutations (
  seq INTEGER NOT NULL,
  household_id TEXT NOT NULL REFERENCES households(id) ON DELETE CASCADE,
  id TEXT NOT NULL,
  payload TEXT NOT NULL CHECK (json_valid(payload)),
  applied INTEGER NOT NULL DEFAULT 0 CHECK (applied IN (0,1)),
  PRIMARY KEY (household_id,seq),
  UNIQUE (household_id,id)
);
CREATE INDEX mutation_pull ON mutations(household_id,applied,seq);
-- A retry does not run AFTER INSERT. Any ID collision with changed content
-- aborts the complete D1 batch; the client can resolve its bad outbox entry.
CREATE TRIGGER mutation_guard BEFORE INSERT ON mutations BEGIN
  SELECT CASE WHEN EXISTS (
    SELECT 1 FROM mutations m WHERE m.household_id=NEW.household_id
      AND m.id=NEW.id AND m.payload<>NEW.payload
  ) THEN RAISE(ABORT,'mutation_id_conflict') END;
  SELECT CASE WHEN NOT EXISTS (
    SELECT 1 FROM mutations m WHERE m.household_id=NEW.household_id AND m.id=NEW.id
  ) AND (SELECT mutation_count FROM households WHERE id=NEW.household_id)>=20000
  THEN RAISE(ABORT,'history_limit') END;
END;
CREATE TRIGGER mutation_count AFTER INSERT ON mutations BEGIN
  UPDATE households SET mutation_count=mutation_count+1 WHERE id=NEW.household_id;
END;
CREATE TRIGGER list_create AFTER INSERT ON mutations
WHEN json_extract(NEW.payload,'$.type')='list.create' BEGIN
  INSERT INTO lists(household_id,id,name)
    VALUES(NEW.household_id,json_extract(NEW.payload,'$.listId'),json_extract(NEW.payload,'$.name'))
    ON CONFLICT(household_id,id) DO NOTHING;
  UPDATE mutations SET applied=changes() WHERE household_id=NEW.household_id AND seq=NEW.seq;
END;
CREATE TRIGGER list_patch AFTER INSERT ON mutations
WHEN json_extract(NEW.payload,'$.type')='list.patch' BEGIN
  UPDATE lists SET name=json_extract(NEW.payload,'$.patch.name')
    WHERE household_id=NEW.household_id AND id=json_extract(NEW.payload,'$.listId') AND deleted=0;
  UPDATE mutations SET applied=changes() WHERE household_id=NEW.household_id AND seq=NEW.seq;
END;
CREATE TRIGGER list_delete AFTER INSERT ON mutations
WHEN json_extract(NEW.payload,'$.type')='list.delete' BEGIN
  INSERT INTO lists(household_id,id,name,deleted)
    VALUES(NEW.household_id,json_extract(NEW.payload,'$.listId'),'',1)
    ON CONFLICT(household_id,id) DO UPDATE SET deleted=1,name='' WHERE lists.deleted=0;
  UPDATE mutations SET applied=changes() WHERE household_id=NEW.household_id AND seq=NEW.seq;
  UPDATE items SET deleted=1,name='',quantity='',note=''
    WHERE household_id=NEW.household_id AND list_id=json_extract(NEW.payload,'$.listId') AND deleted=0;
END;
CREATE TRIGGER item_create AFTER INSERT ON mutations
WHEN json_extract(NEW.payload,'$.type')='item.create' BEGIN
  INSERT INTO items(household_id,list_id,id,name,quantity,note,checked,position)
    SELECT NEW.household_id,json_extract(NEW.payload,'$.listId'),
      json_extract(NEW.payload,'$.itemId'),json_extract(NEW.payload,'$.name'),
      json_extract(NEW.payload,'$.quantity'),json_extract(NEW.payload,'$.note'),
      json_extract(NEW.payload,'$.checked'),json_extract(NEW.payload,'$.position')
    WHERE EXISTS (SELECT 1 FROM lists WHERE household_id=NEW.household_id
      AND id=json_extract(NEW.payload,'$.listId') AND deleted=0)
    ON CONFLICT(household_id,id) DO NOTHING;
  UPDATE mutations SET applied=changes() WHERE household_id=NEW.household_id AND seq=NEW.seq;
END;
CREATE TRIGGER item_patch AFTER INSERT ON mutations
WHEN json_extract(NEW.payload,'$.type')='item.patch' BEGIN
  UPDATE items SET
    name=coalesce(json_extract(NEW.payload,'$.patch.name'),name),
    quantity=coalesce(json_extract(NEW.payload,'$.patch.quantity'),quantity),
    note=coalesce(json_extract(NEW.payload,'$.patch.note'),note),
    checked=coalesce(json_extract(NEW.payload,'$.patch.checked'),checked),
    position=coalesce(json_extract(NEW.payload,'$.patch.position'),position)
    WHERE household_id=NEW.household_id AND id=json_extract(NEW.payload,'$.itemId')
      AND list_id=json_extract(NEW.payload,'$.listId') AND deleted=0
      AND EXISTS (SELECT 1 FROM lists WHERE household_id=NEW.household_id
        AND id=json_extract(NEW.payload,'$.listId') AND deleted=0);
  UPDATE mutations SET applied=changes() WHERE household_id=NEW.household_id AND seq=NEW.seq;
END;
CREATE TRIGGER item_delete AFTER INSERT ON mutations
WHEN json_extract(NEW.payload,'$.type')='item.delete' BEGIN
  INSERT INTO items(household_id,list_id,id,name,quantity,note,checked,position,deleted)
    SELECT NEW.household_id,json_extract(NEW.payload,'$.listId'),json_extract(NEW.payload,'$.itemId'),
      '','','',0,0,1
    WHERE EXISTS (SELECT 1 FROM lists WHERE household_id=NEW.household_id
      AND id=json_extract(NEW.payload,'$.listId') AND deleted=0)
    ON CONFLICT(household_id,id) DO UPDATE SET deleted=1,name='',quantity='',note=''
      WHERE items.deleted=0 AND items.list_id=excluded.list_id;
  UPDATE mutations SET applied=changes() WHERE household_id=NEW.household_id AND seq=NEW.seq;
END;
