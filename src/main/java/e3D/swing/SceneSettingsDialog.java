package e3D.swing;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;

import e3D.RenderLayer;
import e3D.rendering.PerspectiveRenderer;

/** Live rendering options shared by all entities in a viewport. */
@SuppressWarnings("serial")
public class SceneSettingsDialog extends JDialog {

    //========
    // Fields
    //========

    private final RenderPanel panel;

    //==============
    // Constructors
    //==============

    /**
     * Binds the controls to the supplied viewport. Changes affect the panel's
     * render settings, so entities can keep their own geometry and materials.
     */
    public SceneSettingsDialog(RenderPanel panel) {
        this(SwingUtilities.getWindowAncestor(panel), panel);
    }

    protected SceneSettingsDialog(Window owner, RenderPanel panel) {
        super(owner, "Scene settings", ModalityType.MODELESS);
        this.panel = panel;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setResizable(false);

        JPanel body = new JPanel(new BorderLayout(0, 12));
        body.setBorder(BorderFactory.createEmptyBorder(14, 16, 10, 16));
        setContentPane(body);

        JCheckBox lighting = new JCheckBox("Lighting", panel.isLightingEnabled());
        lighting.setToolTipText("Uncheck to render the entire scene at full brightness");
        lighting.addActionListener(e -> panel.setLightingEnabled(lighting.isSelected()));

        JCheckBox filtering = new JCheckBox("Texture filtering", panel.isTextureFilteringEnabled());
        filtering.setToolTipText("Smooth opaque mesh textures with mipmaps. Turn off for faster nearest sampling.");
        filtering.addActionListener(event -> panel.setTextureFilteringEnabled(filtering.isSelected()));

        JCheckBox continuous = new JCheckBox("Continuous rendering", panel.isContinuousRendering());
        continuous.setToolTipText("When off, active animations and camera input still request frames");
        continuous.addActionListener(e -> panel.setContinuousRendering(continuous.isSelected()));

        JPanel sceneOptions = new JPanel(new GridLayout(0, 2, 8, 6));
        sceneOptions.setBorder(BorderFactory.createTitledBorder("Rendering"));
        sceneOptions.add(lighting);
        sceneOptions.add(filtering);

        sceneOptions.add(new JLabel("Render pixel limit"));
        sceneOptions.add(createResolutionSelector());
        sceneOptions.add(new JLabel("Render scale (Q)"));
        sceneOptions.add(createScaleSpinner());

        JSpinner animation = new JSpinner(new SpinnerNumberModel(panel.getAnimationFps(), 1, 1000, 1));
        animation.addChangeListener(event -> panel.setAnimationFps((int) animation.getValue()));
        sceneOptions.add(new JLabel("Animation FPS"));
        sceneOptions.add(animation);

        JSpinner camera = new JSpinner(new SpinnerNumberModel(panel.getCameraFps(), 1, 1000, 1));
        camera.addChangeListener(event -> panel.setCameraFps((int) camera.getValue()));
        sceneOptions.add(new JLabel("Camera FPS"));
        sceneOptions.add(camera);

        int maximum = PerspectiveRenderer.MAX_RASTER_THREADS;
        JSpinner threads = new JSpinner(new SpinnerNumberModel(panel.getRasterThreads(), 1, maximum, 1));
        threads.setToolTipText("Maximum threads for opaque meshes, including streamed textures. 1 disables parallel work.");
        threads.addChangeListener(event -> panel.setRasterThreads((int) threads.getValue()));
        sceneOptions.add(new JLabel("Raster threads"));
        sceneOptions.add(threads);

        JPanel options = new JPanel(new BorderLayout(0, 6));
        JCheckBox stats = new JCheckBox("Show FPS, render time and diagnostics", panel.isPerformanceVisible());
        stats.addActionListener(event -> panel.setPerformanceVisible(stats.isSelected()));
        JPanel toggles = new JPanel(new GridLayout(0, 1));
        toggles.add(continuous);
        toggles.add(stats);

        JCheckBox adaptive = new JCheckBox("Adaptive resolution during camera movement", panel.isAdaptiveResolution());
        adaptive.setToolTipText("Target camera FPS while moving, then restore your selected resolution");
        adaptive.addActionListener(event -> panel.setAdaptiveResolution(adaptive.isSelected()));
        toggles.add(adaptive);
        options.add(toggles, BorderLayout.NORTH);
        options.add(sceneOptions, BorderLayout.CENTER);
        if (panel instanceof ScenePanel viewport) {
            var layers = viewport.getScene().layers();
            if (!layers.isEmpty()) options.add(createLayerControls(layers), BorderLayout.SOUTH);
        }
        body.add(options, BorderLayout.NORTH);

        JButton close = new JButton("Close");
        close.addActionListener(e -> dispose());
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        footer.add(close);
        body.add(footer, BorderLayout.SOUTH);

        getRootPane().setDefaultButton(close);
        KeyStroke escape = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
        body.registerKeyboardAction(e -> dispose(), escape, JComponent.WHEN_IN_FOCUSED_WINDOW);
        pack();
        setLocationRelativeTo(owner);
    }

    //==================
    // Internal Methods
    //==================

    private JScrollPane createLayerControls(List<RenderLayer> layers) {
        JPanel rows = new JPanel(new GridLayout(0, 2, 8, 4));
        rows.add(new JLabel("Visible"));
        rows.add(new JLabel("Draw order"));

        for (RenderLayer layer : layers) {
            JCheckBox visible = new JCheckBox(layer.getName(), layer.isVisible());
            visible.addActionListener(event -> {
                layer.setVisible(visible.isSelected());
                panel.invalidateFrame();
            });
            rows.add(visible);

            var range = new SpinnerNumberModel(layer.getOrder(), Integer.MIN_VALUE, Integer.MAX_VALUE, 1);
            JSpinner order = new JSpinner(range);
            order.setToolTipText("Equal orders share depth. Higher orders draw on top.");
            order.addChangeListener(event -> {
                layer.setOrder((int) order.getValue());
                panel.invalidateFrame();
            });
            rows.add(order);
        }

        JScrollPane scroll = new JScrollPane(rows);
        scroll.setBorder(BorderFactory.createTitledBorder("Layers"));
        Dimension content = rows.getPreferredSize();
        int height = Math.min(180, content.height + 32);
        scroll.setPreferredSize(new Dimension(Math.min(400, content.width + 32), height));
        return scroll;
    }

    private JSpinner createScaleSpinner() {
        JSpinner spinner = new JSpinner(new SpinnerNumberModel(panel.getRenderScale(), 1, 120, 1));
        spinner.setToolTipText("Quality from 1 to 120. The buffer never exceeds the panel size.");
        spinner.addChangeListener(event -> {
            int scale = (int) spinner.getValue();
            if (scale != panel.getRenderScale()) panel.setRenderScale(scale);
        });

        java.beans.PropertyChangeListener change = event -> spinner.setValue(panel.getRenderScale());
        var resize = new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent event) {
                spinner.setValue(panel.getRenderScale());
            }
        };
        panel.addPropertyChangeListener("renderPixelLimit", change);
        panel.addComponentListener(resize);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent event) {
                panel.removePropertyChangeListener("renderPixelLimit", change);
                panel.removeComponentListener(resize);
            }
        });
        return spinner;
    }

    private JComboBox<String> createResolutionSelector() {
        long[] limits = { 640L * 360, 960L * 640, 1280L * 720, 1920L * 1080, 0 };
        String[] names = { "640 × 360", "960 × 640", "1280 × 720", "1920 × 1080", "Panel size" };
        JComboBox<String> selector = new JComboBox<>(names);
        selector.setToolTipText("Preserves aspect ratio and never upscales small panels");
        java.beans.PropertyChangeListener update = event -> selectLimit(selector, limits);
        panel.addPropertyChangeListener("renderPixelLimit", update);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent event) {
                panel.removePropertyChangeListener("renderPixelLimit", update);
            }
        });

        selectLimit(selector, limits);
        selector.addActionListener(event -> {
            int index = selector.getSelectedIndex();
            if (index >= 0 && index < limits.length) panel.setRenderPixelLimit(limits[index]);
        });
        return selector;
    }

    private void selectLimit(JComboBox<String> selector, long[] limits) {
        long pixels = panel.getRenderPixelLimit();
        for (int i = 0; i < limits.length; i++) {
            if (limits[i] == pixels) {
                selector.setSelectedIndex(i);
                return;
            }
        }

        // replace the custom item without selecting a preset during a wheel gesture
        selector.setSelectedIndex(-1);
        if (selector.getItemCount() > limits.length) selector.removeItemAt(limits.length);
        selector.addItem(pixels + " pixels");
        selector.setSelectedIndex(limits.length);
    }

}