<?php
// Dosya Yolu: REPO_ROOT/extensions/opencart/turkuaz-entitlement-api/tests/database_lifecycle_integration.php
// Amac: Gercek MariaDB ile lisans lifecycle ve cihaz yarisi dogrulamasi
// Modul - PHP Test
// Version: 0.2.1
// Aciklama: Izole CI database, mevcut installer schema ve ayri connection fixture
// Bagimli Oldugu Katman: Test | Repo/Model | Controller
// Only a disposable loopback CI database is supported. No production connection options.
if (PHP_SAPI !== 'cli' || getenv('UNIZIP_DB_TEST') !== '1') {
    fwrite(STDERR, "Disposable CI database opt-in required.\n");
    exit(1);
}
define('DB_PREFIX', 'fixture_');
class Model { public $db; }
class Controller { public $db; }

require_once dirname(__DIR__) . '/upload/catalog/model/extension/module/turkuaz_entitlement_api.php';
require_once dirname(__DIR__) . '/upload/admin/controller/extension/module/turkuaz_entitlement_api.php';

class IntegrationDb {
    private $connection;
    public function __construct() {
        mysqli_report(MYSQLI_REPORT_ERROR | MYSQLI_REPORT_STRICT);
        $port = filter_var(getenv('UNIZIP_DB_PORT'), FILTER_VALIDATE_INT,
            array('options' => array('min_range' => 1, 'max_range' => 65535)));
        if ($port === false || getenv('UNIZIP_DB_PASSWORD') !== 'fixture-only') {
            throw new RuntimeException('Invalid CI database configuration');
        }
        $this->connection = mysqli_init();
        $this->connection->options(MYSQLI_OPT_CONNECT_TIMEOUT, 5);
        $this->connection->real_connect('127.0.0.1', 'unizip_ci', getenv('UNIZIP_DB_PASSWORD'), 'unizip_ci', $port);
        $this->connection->set_charset('utf8');
        $this->query("SET SESSION lock_wait_timeout = 10");
    }
    public function escape($value) { return $this->connection->real_escape_string($value); }
    public function getLastId() { return $this->connection->insert_id; }
    public function query($sql) {
        $result = $this->connection->query($sql);
        if ($result === true) return true;
        $rows = $result->fetch_all(MYSQLI_ASSOC);
        $result->free();
        return (object) array('num_rows' => count($rows), 'rows' => $rows, 'row' => $rows ? $rows[0] : array());
    }
}

function fixtureCheck($condition, $message) {
    if (!$condition) throw new RuntimeException($message);
}

function fixtureModel($db) {
    $model = new ModelExtensionModuleTurkuazEntitlementApi();
    $model->db = $db;
    return $model;
}

function fixtureActivate($model, $id, $device, $token) {
    return $model->activateDevice(array('entitlement_id' => $id), $device, 'CI device', $token, '5');
}

function fixtureValidate($model, $device, $token, $project = 'UNIZIP', $store = 7) {
    return $model->validateToken($token, $device, $project, $store, '5');
}

function fixtureWorker($id, $device) {
    $model = fixtureModel(new IntegrationDb());
    // A stdin barrier releases independent PHP processes together.
    echo "READY\n";
    flush();
    if (trim((string)fgets(STDIN)) !== 'GO') throw new RuntimeException('Missing worker start barrier');
    $result = fixtureActivate($model, $id, $device, 'token-' . $device);
    echo json_encode($result['success'] ? 'ok' : $result['code']) . "\n";
}

if (isset($argv[1]) && $argv[1] === '--worker') {
    fixtureWorker((int)$argv[2], $argv[3]);
    exit(0);
}

function fixtureReadWorkerLine($stream) {
    stream_set_timeout($stream, 20);
    $line = fgets($stream);
    if ($line === false || stream_get_meta_data($stream)['timed_out']) throw new RuntimeException('Worker timeout');
    return trim($line);
}

function fixtureActivationRace($id) {
    $workers = array();
    try {
        foreach (array('a', 'b') as $device) {
            $process = proc_open(array(PHP_BINARY, __FILE__, '--worker', (string)$id, $device),
                array(0 => array('pipe', 'r'), 1 => array('pipe', 'w'), 2 => array('pipe', 'w')), $pipes);
            if (!is_resource($process)) throw new RuntimeException('Worker start failed');
            $workers[$device] = array($process, $pipes);
        }
        foreach ($workers as $worker) fixtureCheck(fixtureReadWorkerLine($worker[1][1]) === 'READY', 'Worker not ready');
        foreach ($workers as $worker) {
            fwrite($worker[1][0], "GO\n");
            fflush($worker[1][0]);
        }
        $outcomes = array();
        foreach ($workers as $device => $worker) {
            $outcomes[$device] = json_decode(fixtureReadWorkerLine($worker[1][1]), true);
        }
        foreach ($workers as $device => $worker) {
            foreach ($worker[1] as $pipe) fclose($pipe);
            $exit = proc_close($worker[0]);
            unset($workers[$device]);
            fixtureCheck($exit === 0, 'Worker failed');
        }
        return $outcomes;
    } finally {
        foreach ($workers as $worker) {
            proc_terminate($worker[0]);
            foreach ($worker[1] as $pipe) if (is_resource($pipe)) fclose($pipe);
            proc_close($worker[0]);
        }
    }
}

$db = new IntegrationDb();
// Fail before installing if the disposable fixture schema is not empty.
fixtureCheck($db->query('SHOW TABLES')->num_rows === 0, 'CI database is not empty');
$installer = new ControllerExtensionModuleTurkuazEntitlementApi();
$installer->db = $db;
$installer->install();
$db->query("CREATE TABLE fixture_order (order_id INT PRIMARY KEY, customer_id INT NOT NULL,
    store_id INT NOT NULL, order_status_id INT NOT NULL) ENGINE=InnoDB");
$db->query("CREATE TABLE fixture_order_product (order_product_id INT PRIMARY KEY, order_id INT NOT NULL,
    product_id INT NOT NULL, quantity INT NOT NULL) ENGINE=InnoDB");
$db->query("INSERT INTO fixture_order VALUES (30,7,7,5)");
$db->query("INSERT INTO fixture_order_product VALUES (1,30,12,1)");
$model = fixtureModel($db);
$map = array('project_code' => 'UNIZIP', 'entitlement_type' => 'SOFTWARE_LICENSE',
    'entitlement_code' => 'UNIZIP_PRO', 'device_limit' => 1, 'quantity' => 1, 'duration_days' => 30);
$entitlement = $model->ensureEntitlement(7,7,30,12,$map);
$id = (int)$entitlement['entitlement_id'];
fixtureCheck($id > 0, 'Entitlement creation failed');
fixtureCheck((int)$model->ensureEntitlement(7,7,30,12,$map)['entitlement_id'] === $id, 'Duplicate entitlement');
$outcomes = fixtureActivationRace($id);
fixtureCheck(count(array_filter($outcomes, function ($v) { return $v === 'ok'; })) === 1, 'Exactly one activation required');
fixtureCheck(count(array_filter($outcomes, function ($v) { return $v === 'device_limit'; })) === 1, 'Device limit race failed');
fixtureCheck($model->activeDeviceCount($id) === 1, 'Persisted limit exceeded');
$winner = array_search('ok', $outcomes, true);
$loser = array_search('device_limit', $outcomes, true);
$oldToken = 'token-' . $winner;
fixtureCheck(fixtureValidate($model, $winner, $oldToken) !== false, 'Valid token denied');
fixtureCheck(fixtureValidate($model, $winner, $oldToken, 'UNIZIP', 8) === false, 'Cross-store token accepted');
fixtureCheck(fixtureValidate($model, $winner, $oldToken, 'OTHER') === false, 'Cross-project token accepted');
fixtureCheck(fixtureValidate($model, $loser, $oldToken) === false, 'Cross-device token accepted');
fixtureCheck(fixtureActivate($model, $id, $winner, 'rotated-token')['success'], 'Active rotation failed');
$model->deactivateToken($oldToken, $winner, 'UNIZIP', 7);
fixtureCheck(fixtureValidate($model, $winner, 'rotated-token') !== false, 'Stale logout revoked rotated token');
fixtureCheck(fixtureValidate($model, $winner, $oldToken) === false, 'Old token accepted');
$model->deactivateToken('rotated-token', $winner, 'UNIZIP', 8);
fixtureCheck(fixtureValidate($model, $winner, 'rotated-token') !== false, 'Cross-store logout changed state');
$model->deactivateToken('rotated-token', $winner, 'UNIZIP', 7);
fixtureCheck(fixtureActivate($model, $id, $loser, 'second-token')['success'], 'Freed slot not reusable');
fixtureCheck(fixtureActivate($model, $id, $winner, 'return-token')['code'] === 'device_limit', 'Inactive reactivation exceeded limit');
$db->query("UPDATE fixture_order SET order_status_id=0 WHERE order_id=30");
fixtureCheck(fixtureValidate($model, $loser, 'second-token') === false, 'Cancelled order accepted');
fixtureCheck(fixtureActivate($model, $id, $loser, 'cancel-token')['code'] === 'entitlement_inactive', 'Cancelled order activated');
$db->query("UPDATE fixture_order SET order_status_id=5 WHERE order_id=30");
fixtureCheck(fixtureValidate($model, $loser, 'second-token') !== false, 'Restored order denied');
$db->query("UPDATE fixture_order_product SET quantity=0 WHERE order_product_id=1");
fixtureCheck(fixtureValidate($model, $loser, 'second-token') === false, 'Zero quantity accepted');
$db->query("UPDATE fixture_order_product SET quantity=1 WHERE order_product_id=1");
$db->query("UPDATE fixture_turkuaz_entitlement SET expires_at=DATE_SUB(NOW(),INTERVAL 1 DAY) WHERE entitlement_id=" . $id);
fixtureCheck(fixtureValidate($model, $loser, 'second-token') === false, 'Expired token accepted');
$db->query("UPDATE fixture_turkuaz_entitlement SET expires_at=DATE_ADD(NOW(),INTERVAL 1 DAY) WHERE entitlement_id=" . $id);
$db->query("INSERT INTO fixture_turkuaz_entitlement_device (entitlement_id,customer_id,project_code,device_id,device_name,token_hash,status,activated_at,last_seen_at)
    SELECT entitlement_id,customer_id,project_code,device_id,device_name,'" . hash('sha256','duplicate-token') . "',0,NOW(),NOW()
    FROM fixture_turkuaz_entitlement_device WHERE entitlement_id=" . $id . " AND status=1");
fixtureCheck(fixtureValidate($model, $loser, 'second-token') === false, 'Ambiguous logical device accepted');
try {
    fixtureActivate($model, $id, $loser, 'another-token');
    throw new LogicException('Duplicate activation accepted');
} catch (RuntimeException $failure) {
    fixtureCheck($failure->getMessage() === 'Ambiguous device record', 'Unexpected duplicate failure');
}
fixtureCheck($db->query('SELECT COUNT(*) AS total FROM fixture_turkuaz_entitlement_device')->num_rows === 1, 'Lock release probe failed');
echo "MariaDB license lifecycle integration PASS\n";
