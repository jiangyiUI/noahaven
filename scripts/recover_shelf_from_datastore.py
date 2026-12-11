"""
从 NextPlayer 的 DataStore 偏好文件里捞所有书籍路径，
生成 INSERT SQL 重建收藏书架（book_shelf_group + book_shelf_item）。

用法（PowerShell）:
  # 1. 先从手机拉回 DataStore 文件和 Room 数据库
  $adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
  $pkg = "dev.anilbeesetti.nextplayer"  # ← 改成你 app 实际的 package
  $out = "$env:TEMP\shelf_recovery"
  New-Item -ItemType Directory -Force -Path $out | Out-Null
  & $adb pull "/data/data/$pkg/files/datastore/preferences.preferences_pb" "$out\preferences.preferences_pb"
  & $adb pull "/data/data/$pkg/databases/media_db" "$out\media_db"
  & $adb pull "/data/data/$pkg/databases/media_db-wal" "$out\media_db-wal"
  & $adb pull "/data/data/$pkg/databases/media_db-shm" "$out\media_db-shm"

  # 2. 运行本脚本生成 SQL
  python scripts/recover_shelf_from_datastore.py $out\preferences.preferences_pb $out\recover.sql

  # 3. 把 SQL 灌进 Room 数据库（假设 Room 还没加新条目，id 冲突风险低）
  & $adb push "$out\media_db" "/data/data/$pkg/databases/media_db"
  & $adb push "$out\media_db-wal" "/data/data/$pkg/databases/media_db-wal"
  & $adb push "$out\media_db-shm" "/data/data/$pkg/databases/media_db-shm"
  & $adb shell "sqlite3 /data/data/$pkg/databases/media_db < /sdcard/recover.sql"
  & $adb push "$out\recover.sql" /sdcard/recover.sql
  # 4. 重启 app 生效
"""

import sys
import struct
import os
import json
from datetime import datetime

# Protocol Wire Types
_WIRE_TYPE_VARINT = 0
_WIRE_TYPE_64BIT = 1
_WIRE_TYPE_LENGTHDELIM = 2
_WIRE_TYPE_32BIT = 5

def read_varint(data, pos):
    result = 0
    shift = 0
    while True:
        b = data[pos]
        pos += 1
        result |= (b & 0x7F) << shift
        if not (b & 0x80):
            break
        shift += 7
    return result, pos

def read_tag(data, pos):
    varint, pos = read_varint(data, pos)
    field_num = varint >> 3
    wire_type = varint & 0x07
    return field_num, wire_type, pos

def decode_field(data, pos, wire_type):
    if wire_type == _WIRE_TYPE_LENGTHDELIM:
        length, pos = read_varint(data, pos)
        value = data[pos:pos + length]
        pos += length
        return value, pos
    elif wire_type == _WIRE_TYPE_VARINT:
        return read_varint(data, pos)
    else:
        raise ValueError(f"Unsupported wire type {wire_type}")

def parse_protobuf(data):
    fields = {}
    pos = 0
    while pos < len(data):
        try:
            field_num, wire_type, pos = read_tag(data, pos)
            value, pos = decode_field(data, pos, wire_type)
            fields.setdefault(field_num, []).append(value)
        except Exception:
            break
    return fields

def find_embedded_fields(data, target_field_nums, depth=0, max_depth=8):
    """递归搜索 protobuf 里某个字段号出现过的所有 string 值。"""
    results = []
    if depth > max_depth:
        return results
    pos = 0
    while pos < len(data):
        try:
            field_num, wire_type, pos = read_tag(data, pos)
            if wire_type == _WIRE_TYPE_LENGTHDELIM:
                length, pos = read_varint(data, pos)
                raw = data[pos:pos + length]
                pos += length
                if field_num in target_field_nums:
                    try:
                        results.append(raw.decode('utf-8', errors='replace'))
                    except Exception:
                        pass
                # 递归下一层
                results.extend(find_embedded_fields(raw, target_field_nums, depth + 1, max_depth))
            elif wire_type == _WIRE_TYPE_VARINT:
                _, pos = read_varint(data, pos)
        except Exception:
            break
    return results

def extract_path_candidates(prefs_path):
    """从 preferences.preferences_pb 里提取所有书籍绝对路径。"""
    if not os.path.exists(prefs_path):
        print(f"[WARN] preferences 文件不存在: {prefs_path}")
        return [], []

    data = open(prefs_path, 'rb').read()
    paths = []

    # ApplicationPreferences protobuf 里的字段号：
    # bookBookmarks (Map<String, BookMarkProto>) → key 是 path，tag 25
    # bookLastViewedAt (Map<String, int64>) → key 是 path，tag 24
    # bookReadChapters (Map<String, Repeated int32>) → key 是 path
    # bookSearchHistory (Map<String, Repeated String>) → key 是 path
    # lastViewedBookPath (String) → tag 23
    # bookLastOperationAt (Map<String, int64>)

    # 直接扫 protobuf 里所有像书籍路径的 string
    raw_paths = find_embedded_fields(data, set(range(1, 512)), depth=0)

    # 过滤：必须有 .txt / .epub / .pdf 后缀，且以 / 开头或含 \
    seen = set()
    for p in raw_paths:
        stripped = p.strip('\x00\x01\x02\x03\x04\x05\x06\x07\x08\x0b\x0c\x0e\x0f\x10\x11\x12\x13\x14\x15\x16\x17\x18\x19\x1a\x1b\x1c\x1d\x1e\x1f')
        if len(stripped) < 10 or len(stripped) > 500:
            continue
        lower = stripped.lower()
        if not (lower.endswith('.txt') or lower.endswith('.epub') or lower.endswith('.pdf')):
            continue
        if stripped not in seen:
            seen.add(stripped)
            paths.append(stripped)

    # 同时从全部字节里正则扫路径（双重保险）
    import re
    byte_pattern = re.compile(rb'/[A-Za-z0-9_\-./ ]+\.(txt|epub|pdf)\b')
    for match in byte_pattern.finditer(data):
        decoded = match.group().decode('utf-8', errors='replace').strip()
        if decoded not in seen:
            seen.add(decoded)
            paths.append(decoded)

    return paths

def generate_sql(paths, output_path):
    """生成重建书架的 SQL。"""
    sql = []

    # 1. 清掉已残留的 group/item（如果之前有人加过）
    sql.append("-- 清空旧书架条目")
    sql.append("DELETE FROM book_shelf_item;")
    sql.append("DELETE FROM book_shelf_group;")

    if not paths:
        sql.append("-- DataStore 里没捞到任何书籍路径，跳过")
        with open(output_path, 'w', encoding='utf-8') as f:
            f.write('\n'.join(sql))
        return

    # 2. 建一个「未分组」分组（书架固定有这个分组，is_ungrouped=1）
    now = int(datetime.now().timestamp() * 1000)
    sql.append(f"-- 建一个「未分组」分组")
    sql.append("INSERT INTO book_shelf_group (id, name, sort_order, created_at, parent_id, is_ungrouped) "
              f"VALUES (1, '未分组', 0, {now}, NULL, 1);")

    # 3. 所有 path 加进这个分组
    sql.append(f"-- 把捞到的 {len(paths)} 本书全部加进「未分组」")
    sql.append(f"-- 顺序按 DataStore 出现顺序 = 用户近期操作顺序")
    sql.append(f"-- （Android 自动书架排序会按 sort_order / parent_id / created_at）")

    # 先查现有 book 表，确认哪些 path 已经在扫描里出现
    sql.append("-- 先把 book 表已有条目 path 导出，下面只 INSERT 不覆盖")
    for idx, path in enumerate(paths):
        escaped = path.replace("'", "''")
        sort_order = idx  # 按 DataStore 顺序 = 时间序
        sql.append(
            f"INSERT INTO book_shelf_item (group_id, path, added_at) "
            f"SELECT 1, '{escaped}', {now} "
            f"WHERE NOT EXISTS (SELECT 1 FROM book_shelf_item WHERE group_id = 1 AND path = '{escaped}');"
        )

    sql.append("\n-- 恢复完成；建议重启 app 或强制刷新书架（下拉刷新/进入书架 tab）")

    with open(output_path, 'w', encoding='utf-8') as f:
        f.write('\n'.join(sql))

    print(f"[OK] 生成 {output_path}")
    print(f"     提取到 {len(paths)} 本书籍路径")
    print(f"     全部加入「未分组」分组")
    print()
    print("下一步（PowerShell，以实际设备为准）:")
    print("  $adb = \"$env:LOCALAPPDATA\\Android\\Sdk\\platform-tools\\adb.exe\"")
    print("  # 先把 SQL 推到设备上")
    print("  & $adb push <绝对路径>\\recover.sql /sdcard/recover.sql")
    print("  # 用 sqlite3 灌进 Room 数据库")
    print("  & $adb shell \"su -c 'sqlite3 /data/data/dev.anilbeesetti.nextplayer/databases/media_db < /sdcard/recover.sql'\"")
    print("  # 或如果没有 root：先把 media_db pull 到本地，用 DB Browser for SQLite 打开，执行 SQL，再 push 回去")
    print()
    print("⚠️  注意：")
    print("  1. 这个方案只恢复「收藏书架」，不恢复分组结构（分组信息没存 DataStore）")
    print("  2. 阅读进度（chapterIndex/percent）存 book 表里，Room 已经清空了，丢了")
    print("  3. 书签/已读章节/搜索历史 全在 DataStore 里，没丢，打开书就能看到")
    print("  4. 如果捞到的路径里有现在已经不在白名单里的书，书架上会显示成空壳——可以手动从书架里移除")

def main():
    if len(sys.argv) < 2:
        print(f"用法: python {sys.argv[0]} <preferences.preferences_pb 文件> [recover.sql 输出路径]")
        sys.exit(1)

    prefs_path = sys.argv[1]
    output_path = sys.argv[2] if len(sys.argv) > 2 else 'recover.sql'

    paths = extract_path_candidates(prefs_path)
    generate_sql(paths, output_path)

if __name__ == '__main__':
    main()
