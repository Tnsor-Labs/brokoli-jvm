import dev.brokoli.pipeline.Pipeline
import dev.brokoli.pipeline.SinkDb
import dev.brokoli.pipeline.SourceDb
import dev.brokoli.pipeline.NodeMap
import dev.brokoli.pipeline.SourceFile
import dev.brokoli.pipeline.TaskNode
import dev.brokoli.pipeline.TaskProject
import groovy.json.JsonOutput
import groovy.json.JsonSlurper

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.TimeUnit

def server = System.getenv('BROKOLI_E2E_SERVER')
def apiKey = System.getenv('BROKOLI_E2E_API_KEY')
assert server : 'BROKOLI_E2E_SERVER is not set: run-on-core needs a running core server'
assert apiKey : 'BROKOLI_E2E_API_KEY is not set: run-on-core needs the core server\'s API key'

def http = HttpClient.newHttpClient()
def json = new JsonSlurper()

def send = { String method, String path, HttpRequest.BodyPublisher body, String contentType ->
    def request = HttpRequest.newBuilder(URI.create(server + path))
            .header('Authorization', "Bearer ${apiKey}")
            .header('Content-Type', contentType)
            .method(method, body)
            .build()
    def response = http.send(request, HttpResponse.BodyHandlers.ofString())
    assert response.statusCode() in 200..299 : "${method} ${path} returned ${response.statusCode()}: ${response.body()}"
    json.parseText(response.body())
}
def get = { String path -> send('GET', path, HttpRequest.BodyPublishers.noBody(), 'application/json') }
def post = { String path, Object body ->
    send('POST', path, HttpRequest.BodyPublishers.ofString(JsonOutput.toJson(body)), 'application/json')
}

def classes = new File(basedir, 'target/classes')
def taskJars = new File(localRepositoryPath, 'dev/brokoli/brokoli-task').listFiles().findAll { it.isDirectory() }
        .collectMany { version -> version.listFiles().findAll { it.name == "brokoli-task-${version.name}.jar" } }
assert taskJars.size() == 1 : "expected one brokoli-task jar under ${localRepositoryPath}, found ${taskJars}"
def tasks = new URLClassLoader([classes.toURI().toURL()] as URL[], getClass().classLoader)

def readings = File.createTempFile('readings', '.json')
readings.deleteOnExit()
readings.text = JsonOutput.toJson([[sensor: 'north', count: 3], [sensor: 'east', count: 0],
        [sensor: 'south', count: 5]])

def project = TaskProject.of(classes.toPath(), [taskJars[0].toPath()])
def pipelineNamed = { String name -> Pipeline.builder("${name} ${UUID.randomUUID()}").project(project).build() }
def store = { bundle ->
    def archive = new ByteArrayOutputStream()
    def digest = bundle.writeTo(archive)
    def stored = send('POST', "/api/task-bundles-v2/${digest}",
            HttpRequest.BodyPublishers.ofByteArray(archive.toByteArray()), 'application/octet-stream')
    assert stored.digest == digest
}
def upload = { bundle ->
    def pluginArchive = new File(basedir, "target/run-on-core-1.0-${bundle.method()}.tar.gz").bytes
    def pluginDigest = 'sha256:' + MessageDigest.getInstance('SHA-256').digest(pluginArchive).encodeHex()
    def digest = bundle.digest()
    assert digest == pluginDigest : "the pipeline packaged ${bundle.method()} as ${digest}, but the plugin's bundle is ${pluginDigest}"
    store(bundle)
}
def finished = ['success', 'failed', 'cancelled']
def waitSeconds = 120
def runToEnd = { Pipeline built, Map parameters, Closure uploadBundle = upload ->
    built.taskBundles().each(uploadBundle)
    def pipeline = send('POST', '/api/pipelines', HttpRequest.BodyPublishers.ofString(built.toJson()),
            'application/json')
    def run = post("/api/pipelines/${pipeline.id}/run", [parameters: parameters])
    def deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(waitSeconds)
    def detail = get("/api/runs/${run.id}")
    while (!(detail.status in finished) && System.nanoTime() < deadline) {
        sleep 500
        detail = get("/api/runs/${run.id}")
    }
    assert detail.status in finished : "run ${run.id} did not finish within ${waitSeconds} s, its last status was ${detail.status}"
    detail
}
def runToSuccess = { Pipeline built, Map parameters ->
    def detail = runToEnd(built, parameters)
    assert detail.status == 'success' : "run ${detail.id} ended ${detail.status}: ${detail.error}"
    detail
}
def rowsOf = { run, node -> get("/api/runs/${run.id}/nodes/${node.nodeId()}/preview").rows }

def scaling = pipelineNamed('JVM SDK end to end')
def readingTasks = tasks.loadClass('com.example.readings.Readings')
def counted = scaling.sourceFile('Read readings', SourceFile.options().path(readings.absolutePath).format('json'))
        .then(scaling.task(readingTasks, 'counted'))
def scale = counted.then(scaling.task(readingTasks, 'scale'))
assert scaling.taskBundles()*.method() == ['counted', 'scale']

def scaled = runToSuccess(scaling, [factor: 3])
assert scaled.parameters == [factor: 3]
assert rowsOf(scaled, counted) == [[sensor: 'north', count: 3], [sensor: 'south', count: 5]]
assert rowsOf(scaled, scale) == [[sensor: 'north', count: 9, unit: 'kWh'], [sensor: 'south', count: 15, unit: 'kWh']]

def database = File.createTempFile('photos', '.db')
database.deleteOnExit()
def taken = [north: (0..255).toList(), east: 'abc'.bytes.toList(), south: []]
def hex = { bytes -> bytes.collect { String.format('%02X', it) }.join() }

def photos = pipelineNamed('JVM SDK binary column')
def photoTasks = tasks.loadClass('com.example.readings.Photos')
photos.sourceDb('Read photos', SourceDb.options().uri(database.absolutePath).query("""
        CREATE TABLE taken (sensor TEXT, photo BLOB);
        CREATE TABLE stored (sensor TEXT, photo BLOB);
        INSERT INTO taken VALUES ${taken.collect { sensor, bytes -> "('${sensor}', x'${hex(bytes)}')" }.join(', ')};
        SELECT sensor, photo FROM taken"""))
        .then(photos.task(photoTasks, 'reversed'))
        .then(photos.task(photoTasks, 'doubled'))
        .then(photos.sinkDb('Store photos', SinkDb.options().uri(database.absolutePath).table('stored')))
assert photos.taskBundles()*.method() == ['reversed', 'doubled']
runToSuccess(photos, [:])

def check = pipelineNamed('JVM SDK stored bytes')
def stored = check.sourceDb('Read stored photos', SourceDb.options().uri(database.absolutePath)
        .query('SELECT sensor, typeof(photo) AS type, hex(photo) AS photo FROM stored ORDER BY rowid'))
def reversedTwice = taken.collect { sensor, bytes ->
    [sensor: sensor, type: 'blob', photo: hex(bytes.reverse()) * 2]
}
assert rowsOf(runToSuccess(check, [:]), stored) == reversedTwice

def paymentTasks = tasks.loadClass('com.example.readings.Payments')
def paying = { String method ->
    def payment = pipelineNamed("JVM SDK ${method}")
    payment.sourceFile('Read readings', SourceFile.options().path(readings.absolutePath).format('json'))
            .then(payment.task(paymentTasks, method, TaskNode.options().retries(2).retryDelay(Duration.ofMillis(100))))
    payment
}
def newLedger = {
    def ledger = File.createTempFile('ledger', '.txt')
    ledger.deleteOnExit()
    ledger
}

def once = paying('payOnce')
def onceLedger = newLedger()
assert once.taskBundles()*.effects() == ['non_idempotent']
def onceRun = runToEnd(once, [ledger: onceLedger.absolutePath])
assert onceRun.status == 'failed'
assert onceRun.error.contains('java.io.IOException: the bank did not answer')
assert onceLedger.readLines() == ['paid']

def keyed = paying('payWithKey')
def keyedLedger = newLedger()
assert keyed.taskBundles()*.effects() == ['idempotent_with_key']
runToSuccess(keyed, [ledger: keyedLedger.absolutePath])
def keys = keyedLedger.readLines()
assert keys.size() == 2
assert keys[0] ==~ /[0-9a-f]{64}/
assert keys[0] == keys[1]

def payments = File.createTempFile('payments', '.json')
payments.deleteOnExit()
payments.text = JsonOutput.toJson([[id: 1, amount: 10.5], [id: 2, amount: -3.25], [id: 3, amount: 7.5]])
def ports = pipelineNamed('JVM SDK several outputs and inputs')
def orderTasks = tasks.loadClass('com.example.readings.Orders')
def parts = ports.sourceFile('Read payments', SourceFile.options().path(payments.absolutePath).format('json'))
        .then(ports.task(orderTasks, 'split'))
def report = ports.task(orderTasks, 'report', TaskNode.options().input('file', parts.output('archive'))
        .input('count', parts.output('count')), parts.output('orders'), parts.output('refunds'))
def rejected = parts.output('rejected').then(ports.task(orderTasks, 'size'))
assert ports.validate() == []
def portsRun = runToSuccess(ports, [limit: 4])
assert rowsOf(portsRun, report) == [[paid: 2, returned: 2, count: 3, file: 'text/plain; charset=utf-8', corrected: false, limit: 4]]
assert rowsOf(portsRun, rejected) == [[rows: 0]]

def results = pipelineNamed('JVM SDK a file and a value')
def read = results.sourceFile('Read payments', SourceFile.options().path(payments.absolutePath).format('json'))
def receipt = results.task(orderTasks, 'receipt', results.task(orderTasks, 'invoice', read),
        results.task(orderTasks, 'total', read))
def totals = results.task(orderTasks, 'total', TaskNode.options().map(NodeMap.over(read)))
assert results.validate() == []
def resultsRun = runToSuccess(results, [:])
assert rowsOf(resultsRun, receipt) == [[type: 'application/pdf', size: 3, total: 14.75]]
assert rowsOf(resultsRun, totals)*.result.sort() == [-3.25, 7.5, 10.5]

def several = pipelineNamed('JVM SDK several files')
def paid = several.sourceFile('Read payments', SourceFile.options().path(payments.absolutePath).format('json'))
def csv = [[name: 'order-1', type: 'text/csv', size: 6], [name: 'order-2', type: 'text/csv', size: 7],
        [name: 'order-3', type: 'text/csv', size: 5]]
def sizes = several.task(orderTasks, 'sizes', several.task(orderTasks, 'files', paid))
def sizesPerItem = several.task(orderTasks, 'sizes',
        several.task(orderTasks, 'files', TaskNode.options().map(NodeMap.over(paid))))
def receipts = several.task(orderTasks, 'receipts', paid)
def counts = several.task(orderTasks, 'counts', receipts.output('paid'), receipts.output('refunded'))
assert several.validate() == []
def severalRun = runToSuccess(several, [:])
assert rowsOf(severalRun, sizes) == csv
assert rowsOf(severalRun, sizesPerItem) == csv
assert rowsOf(severalRun, counts) == [[paid: 3, type: 'text/plain', refunded: 0]]

def tooMany = pipelineNamed('JVM SDK a file for each item')
def each = tooMany.sourceFile('Read payments', SourceFile.options().path(payments.absolutePath).format('json'))
tooMany.task(orderTasks, 'stored', tooMany.task(orderTasks, 'invoice', TaskNode.options().map(NodeMap.over(each))))
def tooManyRun = runToEnd(tooMany, [:])
assert tooManyRun.status == 'failed'
assert tooManyRun.error.contains('input is 3 files, expected one file: a node that runs once per item')

def durations = pipelineNamed('JVM SDK durations')
def delays = durations.sourceFile('Read payments', SourceFile.options().path(payments.absolutePath).format('json'))
        .then(durations.task(orderTasks, 'delays'))
def longest = delays.then(durations.task(orderTasks, 'longest'))
def durationsRun = runToSuccess(durations, [:])
def duration = { String seconds, int nanos -> ['$bptd': 'duration', seconds: seconds, nanos: nanos] }
assert rowsOf(durationsRun, delays) == [[id: 1, late: duration('1', 500000000)], [id: 2, late: duration('3', 0)],
        [id: 3, late: duration('4', 500000000)]]
assert rowsOf(durationsRun, longest) == [[result: duration('4', 500000000)]]

def newerJava = 99
def newerClasses = Files.createTempDirectory('newer-classes').toFile()
classes.eachFileRecurse { file ->
    def copy = new File(newerClasses, classes.toPath().relativize(file.toPath()).toString())
    if (file.directory) {
        copy.mkdirs()
    } else {
        def body = file.bytes
        if (file.name.endsWith('.class')) {
            body[7] = (byte) (newerJava + 44)
        }
        copy.bytes = body
    }
}
def tooNew = Pipeline.builder("JVM SDK newer Java ${UUID.randomUUID()}")
        .project(TaskProject.of(newerClasses.toPath(), [taskJars[0].toPath()])).build()
def tooNewLedger = newLedger()
tooNew.sourceFile('Read readings', SourceFile.options().path(readings.absolutePath).format('json'))
        .then(tooNew.task(paymentTasks, 'payOnce'))
def tooNewRun = runToEnd(tooNew, [ledger: tooNewLedger.absolutePath], store)
newerClasses.deleteDir()
assert tooNewRun.status == 'failed'
assert tooNewRun.error =~ /requires jvm >=99, and this machine has \d+/
assert tooNewLedger.readLines() == []

true
